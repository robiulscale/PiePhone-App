package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.CallDirection
import com.example.core.model.CallHistoryItem
import com.example.core.model.CallOutcome
import com.example.core.model.SipAccount
import com.example.core.model.SipTransport
import com.example.core.security.KeystoreSecretStore
import com.example.data.database.SettingsDataStore
import com.example.data.database.SoftphoneDatabase
import com.example.data.repositories.SoftphoneRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `app name matches MySoftphone`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("MySoftphone", appName)
    }

    @Test
    fun `save account and call history in Room repository without plaintext password in entity`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = SoftphoneDatabase.getInstance(context)
        val dao = db.softphoneDao()
        val repo = SoftphoneRepository(
            context = context,
            dao = dao,
            secretStore = KeystoreSecretStore(context),
            settingsDataStore = SettingsDataStore(context)
        )
        repo.clearCallHistory()

        val id = repo.saveAccount(
            account = SipAccount(
                accountName = "Office SIP",
                displayName = "Desk 101",
                username = "101",
                authUsername = "101",
                domain = "sip.office.local",
                port = 5060,
                transport = SipTransport.TCP
            ),
            newPassword = null,
            newTurnCredential = null
        )
        assertTrue(id > 0L)

        val stored = repo.getAccountsOnce().first { it.id == id }
        assertEquals("Office SIP", stored.accountName)
        assertFalse(stored.hasPassword)

        repo.recordCallHistory(
            CallHistoryItem(
                accountId = id,
                accountName = "Office SIP",
                remoteNumberOrUri = "sip:102@sip.office.local",
                remoteDisplayName = "102",
                direction = CallDirection.OUTGOING,
                outcome = CallOutcome.ANSWERED,
                isVideoCall = false,
                timestampMs = System.currentTimeMillis(),
                durationSec = 42
            )
        )
        val history = repo.callHistoryFlow.first()
        val matching = history.firstOrNull { it.accountId == id && it.remoteNumberOrUri == "sip:102@sip.office.local" }
        assertEquals(42, matching?.durationSec)
    }

    @Test
    fun `sim call history persists offline with SIM account marker`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = SoftphoneDatabase.getInstance(context)
        val repo = SoftphoneRepository(
            context = context,
            dao = db.softphoneDao(),
            secretStore = KeystoreSecretStore(context),
            settingsDataStore = SettingsDataStore(context)
        )
        repo.clearCallHistory()

        repo.recordCallHistory(
            CallHistoryItem(
                accountId = com.example.telecom.SimCallManager.SIM_ACCOUNT_ID,
                accountName = "SIM 1",
                remoteNumberOrUri = "tel:+8801711000000",
                remoteDisplayName = "+8801711000000",
                direction = CallDirection.OUTGOING,
                outcome = CallOutcome.ANSWERED,
                isVideoCall = false,
                timestampMs = System.currentTimeMillis(),
                durationSec = 95
            )
        )

        val simEntry = repo.callHistoryFlow.first().firstOrNull {
            it.accountId == com.example.telecom.SimCallManager.SIM_ACCOUNT_ID
        }
        assertEquals("SIM 1", simEntry?.accountName)
        assertEquals("tel:+8801711000000", simEntry?.remoteNumberOrUri)
        assertEquals(95, simEntry?.durationSec)
    }

    @Test
    fun `sip digest parser supports stale nonce and spacing`() {
        val raw = """
            SIP/2.0 401 Unauthorized
            Via: SIP/2.0/UDP 10.0.0.2:5060;branch=z9hG4bK-123;received=103.197.154.23;rport=43538
            WWW-Authenticate: Digest realm="103.170.231.10", nonce="abcdef1234", algorithm=MD5, qop="auth", stale=true
            Call-ID: test-call-id
            CSeq: 1 REGISTER
            Content-Length: 0
            
            
        """.trimIndent()
        val parsed = com.example.sip.SipMessageCodec.parse(raw) as com.example.sip.ParsedSipMessage.Response
        val challenge = com.example.sip.SipMessageCodec.parseChallenge(parsed)
        assertEquals("103.170.231.10", challenge?.realm)
        assertEquals("abcdef1234", challenge?.nonce)
        assertEquals("auth", challenge?.qop)
        assertTrue(challenge?.stale == true)
    }

    @Test
    fun `recording storage targets public Recordings MySoftphone folder`() {
        val relPath = com.example.audio.CallRecordingStorage.publicRelativePath()
        assertEquals("Recordings/MySoftphone", relPath)
    }

    @Test
    fun `dual sim resolver maps slot 1 Teletalk and slot 2 Robi without blank iccid collision`() {
        val component = android.content.ComponentName("com.android.phone", "com.android.services.telephony.TelephonyConnectionService")
        val handle1 = android.telecom.PhoneAccountHandle(component, "10")
        val handle2 = android.telecom.PhoneAccountHandle(component, "1")

        val accounts = listOf(
            com.example.telecom.SimAccountResolutionInput(
                handle = handle1,
                accountLabel = "SIM 2",
                apiSubscriptionId = 10,
                telephonyCarrierName = "Robi"
            ),
            com.example.telecom.SimAccountResolutionInput(
                handle = handle2,
                accountLabel = "SIM 1",
                apiSubscriptionId = 1,
                telephonyCarrierName = "Teletalk"
            )
        )
        val subs = listOf(
            com.example.telecom.ResolvedSimSub(
                subscriptionId = 1,
                simSlotIndex = 0,
                displayName = "Teletalk",
                carrierName = "Teletalk",
                iccId = ""
            ),
            com.example.telecom.ResolvedSimSub(
                subscriptionId = 10,
                simSlotIndex = 1,
                displayName = "Robi",
                carrierName = "Robi",
                iccId = ""
            )
        )

        val resolved = com.example.telecom.SimCallManager.resolveSimSlotOptions(accounts, subs)
        assertEquals(2, resolved.size)
        assertEquals(1, resolved[0].slotNumber)
        assertEquals("SIM 1", resolved[0].label)
        assertEquals("Teletalk", resolved[0].subLabel)
        assertEquals(2, resolved[1].slotNumber)
        assertEquals("SIM 2", resolved[1].label)
        assertEquals("Robi", resolved[1].subLabel)
    }
}
