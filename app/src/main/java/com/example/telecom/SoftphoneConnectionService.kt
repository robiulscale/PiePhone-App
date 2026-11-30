package com.example.telecom

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager

/**
 * Android Telecom ConnectionService bridge so MySoftphone integrates cleanly
 * with system call state management and self-managed VoIP calls.
 */
class SoftphoneConnectionService : ConnectionService() {

    override fun onCreateOutgoingConnection(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?
    ): Connection {
        return SoftphoneConnection().apply {
            setAddress(request?.address, TelecomManager.PRESENTATION_ALLOWED)
            setDialing()
        }
    }

    override fun onCreateIncomingConnection(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?
    ): Connection {
        return SoftphoneConnection().apply {
            setAddress(request?.address, TelecomManager.PRESENTATION_ALLOWED)
            setRinging()
        }
    }

    private class SoftphoneConnection : Connection() {
        init {
            connectionProperties = PROPERTY_SELF_MANAGED
            audioModeIsVoip = true
        }

        override fun onAnswer() {
            setActive()
        }

        override fun onReject() {
            setDisconnected(DisconnectCause(DisconnectCause.REJECTED))
            destroy()
        }

        override fun onDisconnect() {
            setDisconnected(DisconnectCause(DisconnectCause.LOCAL))
            destroy()
        }

        override fun onHold() {
            setOnHold()
        }

        override fun onUnhold() {
            setActive()
        }
    }

    companion object {
        private const val ACCOUNT_ID = "mysoftphone_sip_phone_account"

        fun registerPhoneAccount(context: Context) {
            runCatching {
                val telecom = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
                val handle = phoneAccountHandle(context)
                val builder = PhoneAccount.builder(handle, "MySoftphone SIP")
                    .setCapabilities(
                        PhoneAccount.CAPABILITY_SELF_MANAGED or
                            PhoneAccount.CAPABILITY_SUPPORTS_VIDEO_CALLING
                    )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    builder.addSupportedUriScheme(PhoneAccount.SCHEME_SIP)
                }
                telecom.registerPhoneAccount(builder.build())
            }
        }

        fun reportOutgoingCall(context: Context, remoteUri: String) {
            runCatching {
                val telecom = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
                val extras = Bundle().apply {
                    putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, phoneAccountHandle(context))
                }
                telecom.placeCall(Uri.parse(remoteUri), extras)
            }
        }

        private fun phoneAccountHandle(context: Context): PhoneAccountHandle {
            return PhoneAccountHandle(
                ComponentName(context, SoftphoneConnectionService::class.java),
                ACCOUNT_ID
            )
        }
    }
}
