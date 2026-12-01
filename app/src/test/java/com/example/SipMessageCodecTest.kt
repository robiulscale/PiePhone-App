package com.example

import com.example.core.model.SipAccount
import com.example.core.model.SipTransport
import com.example.core.security.KeystoreSecretStore
import com.example.sip.ParsedSipMessage
import com.example.sip.SipMessageCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SipMessageCodecTest {

    private val sampleAccount = SipAccount(
        id = 1L,
        accountName = "Test PBX",
        displayName = "Alice",
        username = "1001",
        authUsername = "1001",
        domain = "pbx.example.com",
        port = 5060,
        transport = SipTransport.UDP
    )

    @Test
    fun `build and parse SIP REGISTER request`() {
        val raw = SipMessageCodec.buildRegister(
            account = sampleAccount,
            localIp = "192.168.1.50",
            localPort = 5060,
            callId = "call-123@192.168.1.50",
            cseq = 1,
            fromTag = "tagabc",
            expiresSec = 300
        )
        val parsed = SipMessageCodec.parse(raw) as? ParsedSipMessage.Request
        assertNotNull(parsed)
        assertEquals("REGISTER", parsed?.method)
        assertEquals("sip:pbx.example.com", parsed?.requestUri)
        assertEquals("1 REGISTER", parsed?.header("CSeq"))
        assertEquals("300", parsed?.header("Expires"))
    }

    @Test
    fun `parse 401 digest challenge and build Authorization header`() {
        val raw401 = "SIP/2.0 401 Unauthorized\r\n" +
            "Via: SIP/2.0/UDP 192.168.1.50:5060;branch=z9hG4bK-1\r\n" +
            "From: <sip:1001@pbx.example.com>;tag=tagabc\r\n" +
            "To: <sip:1001@pbx.example.com>;tag=srv123\r\n" +
            "Call-ID: call-123@192.168.1.50\r\n" +
            "CSeq: 1 REGISTER\r\n" +
            "WWW-Authenticate: Digest realm=\"asterisk\", nonce=\"dcd98b7102dd2f0e8b11d0f600bfb0c093\", qop=\"auth\", algorithm=MD5\r\n" +
            "Content-Length: 0\r\n\r\n"

        val resp = SipMessageCodec.parse(raw401) as? ParsedSipMessage.Response
        assertNotNull(resp)
        assertEquals(401, resp?.statusCode)
        val challenge = SipMessageCodec.parseChallenge(resp!!)
        assertNotNull(challenge)
        assertEquals("asterisk", challenge?.realm)
        assertEquals("auth", challenge?.qop)

        val authHeader = SipMessageCodec.buildAuthorizationHeader(
            challenge = challenge!!,
            username = "1001",
            password = "test-only-credential",
            method = "REGISTER",
            digestUri = "sip:pbx.example.com"
        )
        assertTrue(authHeader.startsWith("Authorization: Digest"))
        assertTrue(authHeader.contains("response=\""))

        val redacted = KeystoreSecretStore.redactSipMessage(authHeader, redact = true)
        assertTrue(redacted.contains("[REDACTED]"))
        assertFalse(redacted.contains("test-only-credential"))
    }

    @Test
    fun `build and parse SDP offer with audio and video`() {
        val sdp = SipMessageCodec.buildSdpOffer(
            localIp = "203.0.113.10",
            audioRtpPort = 16000,
            audioCodecs = listOf("PCMA", "PCMU"),
            includeVideo = true,
            videoRtpPort = 16002,
            videoCodecs = listOf("VP8")
        )
        val info = SipMessageCodec.parseSdp(sdp)
        assertNotNull(info)
        assertEquals("203.0.113.10", info?.remoteIp)
        assertEquals(16000, info?.audioPort)
        assertEquals(8, info?.codecPayloadType)
        assertEquals("PCMA/8000", info?.codecName)
        assertEquals(16002, info?.videoPort)
        assertFalse(info?.isSendOnly ?: true)
    }

    @Test
    fun `parse folded digest challenge and normalize registerRequestUri`() {
        val raw401 = "SIP/2.0 401 Unauthorized\r\n" +
            "Via: SIP/2.0/UDP 103.197.154.23:51234;branch=z9hG4bK-1\r\n" +
            "From: <sip:09649567934@103.170.231.10>;tag=tag1\r\n" +
            "To: <sip:09649567934@103.170.231.10>;tag=srv1\r\n" +
            "Call-ID: c1@103.197.154.23\r\n" +
            "CSeq: 1 REGISTER\r\n" +
            "WWW-Authenticate: Bearer realm=\"unused\"\r\n" +
            "WWW-Authenticate: Digest realm=\"amarip.net\",\r\n" +
            " nonce=\"abc123\", algorithm=\"MD5\", qop=\"auth,auth-int\"\r\n" +
            "Content-Length: 0\r\n\r\n"

        val resp = SipMessageCodec.parse(raw401) as? ParsedSipMessage.Response
        assertNotNull(resp)
        val challenge = SipMessageCodec.parseChallenge(resp!!)
        assertNotNull(challenge)
        assertEquals("amarip.net", challenge?.realm)
        assertEquals("abc123", challenge?.nonce)
        assertEquals("MD5", challenge?.algorithm)
        assertEquals("auth", challenge?.qop)

        val prefixedAccount = sampleAccount.copy(domain = "sip:103.170.231.10/trunk", port = 5060)
        assertEquals("sip:103.170.231.10", SipMessageCodec.registerRequestUri(prefixedAccount))
    }

    @Test
    fun `realm fallback buildRegister uses realm as domain and computes RFC 2617 MD5 qop auth`() {
        val realmAccount = SipAccount(
            id = 2L,
            accountName = "AmarIP",
            displayName = "Bangla Call",
            username = "09649567934",
            authUsername = "",
            domain = "semux.io",
            port = 5060,
            transport = SipTransport.UDP
        )
        val raw = SipMessageCodec.buildRegister(
            account = realmAccount,
            localIp = "103.114.22.97",
            localPort = 58253,
            callId = "call-realm-1@103.114.22.97",
            cseq = 1,
            fromTag = "tagrealm",
            expiresSec = 300
        )
        val parsed = SipMessageCodec.parse(raw) as? ParsedSipMessage.Request
        assertNotNull(parsed)
        assertEquals("sip:semux.io", parsed?.requestUri)
        assertTrue(parsed?.header("From")?.contains("sip:09649567934@semux.io") == true)
        assertTrue(parsed?.header("To")?.contains("sip:09649567934@semux.io") == true)

        val challenge = SipMessageCodec.parseChallenge(
            SipMessageCodec.parse(
                "SIP/2.0 401 Unauthorized\r\n" +
                    "WWW-Authenticate: Digest realm=\"semux.io\", nonce=\"4537f903c3b45aea672afcf0749763a9\", algorithm=MD5, qop=\"auth\"\r\n" +
                    "Content-Length: 0\r\n\r\n"
            ) as ParsedSipMessage.Response
        )
        assertNotNull(challenge)
        val auth = SipMessageCodec.buildAuthorizationHeader(
            challenge = challenge!!,
            username = realmAccount.effectiveAuthUsername,
            password = "sample-secret",
            method = "REGISTER",
            digestUri = SipMessageCodec.registerRequestUri(realmAccount)
        )
        assertTrue(auth.contains("username=\"09649567934\""))
        assertTrue(auth.contains("realm=\"semux.io\""))
        assertTrue(auth.contains("uri=\"sip:semux.io\""))
        assertTrue(auth.contains("qop=auth, nc=00000001"))
    }

    @Test
    fun `buildAuthorizationHeader matches RFC 2617 MD5 qop auth digest structure`() {
        val raw401 = "SIP/2.0 401 Unauthorized\r\n" +
            "WWW-Authenticate: Digest realm=\"testrealm@host.com\", qop=\"auth\", nonce=\"dcd98b7102dd2f0e8b11d0f600bfb0c093\", opaque=\"5ccc069c403ebaf9f0171e9517f40e41\"\r\n" +
            "Content-Length: 0\r\n\r\n"
        val resp = SipMessageCodec.parse(raw401) as ParsedSipMessage.Response
        val challenge = SipMessageCodec.parseChallenge(resp)!!
        val header = SipMessageCodec.buildAuthorizationHeader(
            challenge = challenge,
            username = "Mufasa",
            password = "Circle Of Life",
            method = "GET",
            digestUri = "/dir/index.html"
        )
        val cnonce = Regex("""cnonce="([^"]+)"""").find(header)!!.groupValues[1]
        val responseHex = Regex("""response="([^"]+)"""").find(header)!!.groupValues[1]
        val ha1 = md5Hex("Mufasa:testrealm@host.com:Circle Of Life")
        val ha2 = md5Hex("GET:/dir/index.html")
        val expected = md5Hex("$ha1:dcd98b7102dd2f0e8b11d0f600bfb0c093:00000001:$cnonce:auth:$ha2")
        assertEquals(expected, responseHex)
        assertTrue(header.contains("""opaque="5ccc069c403ebaf9f0171e9517f40e41""""))
    }

    private fun md5Hex(input: String): String =
        java.security.MessageDigest.getInstance("MD5")
            .digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}

