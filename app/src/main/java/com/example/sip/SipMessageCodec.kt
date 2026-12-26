package com.example.sip

import com.example.core.model.SipAccount
import com.example.core.model.SipTransport
import java.security.MessageDigest
import java.util.UUID

sealed class ParsedSipMessage {
    abstract val headers: Map<String, List<String>>
    abstract val body: String
    abstract val raw: String

    fun header(name: String): String? {
        val key = name.lowercase()
        val canonical = when (key) {
            "v" -> "via"
            "f" -> "from"
            "t" -> "to"
            "i" -> "call-id"
            "m" -> "contact"
            "c" -> "content-type"
            "l" -> "content-length"
            else -> key
        }
        return headers[canonical]?.firstOrNull() ?: headers[key]?.firstOrNull()
    }

    fun allHeaders(name: String): List<String> {
        return headers[name.lowercase()].orEmpty()
    }

    data class Request(
        val method: String,
        val requestUri: String,
        override val headers: Map<String, List<String>>,
        override val body: String,
        override val raw: String
    ) : ParsedSipMessage()

    data class Response(
        val statusCode: Int,
        val reasonPhrase: String,
        override val headers: Map<String, List<String>>,
        override val body: String,
        override val raw: String
    ) : ParsedSipMessage()
}

data class DigestChallenge(
    val headerName: String,
    val isProxy: Boolean,
    val realm: String,
    val nonce: String,
    val opaque: String?,
    val qop: String?,
    val algorithm: String,
    val stale: Boolean = false
)

data class SdpMediaInfo(
    val remoteIp: String,
    val audioPort: Int,
    val codecPayloadType: Int,
    val codecName: String,
    val videoPort: Int?,
    val isSendOnly: Boolean
)

object SipMessageCodec {

    fun newBranch(): String = "z9hG4bK-${UUID.randomUUID().toString().replace("-", "").take(16)}"

    fun newTag(): String = UUID.randomUUID().toString().replace("-", "").take(12)

    fun newCallId(localIp: String): String = "${UUID.randomUUID().toString().replace("-", "")}@$localIp"

    fun parse(raw: String): ParsedSipMessage? {
        val normalized = raw
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .replace(Regex("\n[ \t]+"), " ")
        val splitIdx = normalized.indexOf("\n\n")
        val headerPart = if (splitIdx >= 0) normalized.substring(0, splitIdx) else normalized
        val body = if (splitIdx >= 0) normalized.substring(splitIdx + 2) else ""
        val lines = headerPart.split("\n").filter { it.isNotBlank() }
        if (lines.isEmpty()) return null

        val firstLine = lines.first().trim()
        val headers = linkedMapOf<String, MutableList<String>>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val name = line.substring(0, colon).trim().lowercase()
            val value = line.substring(colon + 1).trim()
            headers.getOrPut(name) { mutableListOf() }.add(value)
        }

        return if (firstLine.startsWith("SIP/2.0")) {
            val parts = firstLine.split(" ", limit = 3)
            val code = parts.getOrNull(1)?.toIntOrNull() ?: return null
            val reason = parts.getOrNull(2).orEmpty()
            ParsedSipMessage.Response(code, reason, headers, body, raw)
        } else {
            val parts = firstLine.split(" ", limit = 3)
            if (parts.size < 2) return null
            ParsedSipMessage.Request(parts[0].uppercase(), parts[1], headers, body, raw)
        }
    }

    fun parseChallenge(response: ParsedSipMessage.Response): DigestChallenge? {
        val candidates = buildList {
            response.allHeaders("proxy-authenticate").forEach { add(true to it) }
            response.allHeaders("www-authenticate").forEach { add(false to it) }
        }
        for ((isProxy, rawHeader) in candidates) {
            val trimmed = rawHeader.trim()
            if (!trimmed.startsWith("Digest", ignoreCase = true)) continue
            val paramsText = trimmed.substringAfter(" ", "").trim()
            if (paramsText.isEmpty()) continue

            val params = parseAuthParams(paramsText)
            val realm = params["realm"] ?: continue
            val nonce = params["nonce"] ?: continue
            val qop = params["qop"]
                ?.split(",")
                ?.map { it.trim().trim('"') }
                ?.firstOrNull { it.equals("auth", ignoreCase = true) }
                ?.lowercase()
            val stale = params["stale"]?.equals("true", ignoreCase = true) == true
            val algorithm = params["algorithm"]?.trim('"')?.ifBlank { "MD5" } ?: "MD5"
            return DigestChallenge(
                headerName = if (isProxy) "Proxy-Authorization" else "Authorization",
                isProxy = isProxy,
                realm = realm,
                nonce = nonce,
                opaque = params["opaque"],
                qop = qop,
                algorithm = algorithm,
                stale = stale
            )
        }
        return null
    }

    fun buildAuthorizationHeader(
        challenge: DigestChallenge,
        username: String,
        password: String,
        method: String,
        digestUri: String
    ): String {
        val hashAlg = when {
            challenge.algorithm.equals("SHA-256", ignoreCase = true) -> "SHA-256"
            else -> "MD5"
        }
        val ha1 = hashHex("$username:${challenge.realm}:$password", hashAlg)
        val ha2 = hashHex("$method:$digestUri", hashAlg)
        val cnonce = UUID.randomUUID().toString().replace("-", "").take(12)
        val nc = "00000001"
        val responseDigest = if (challenge.qop == "auth") {
            hashHex("$ha1:${challenge.nonce}:$nc:$cnonce:auth:$ha2", hashAlg)
        } else {
            hashHex("$ha1:${challenge.nonce}:$ha2", hashAlg)
        }

        return buildString {
            append("${challenge.headerName}: Digest ")
            append("""username="$username", """)
            append("""realm="${challenge.realm}", """)
            append("""nonce="${challenge.nonce}", """)
            append("""uri="$digestUri", """)
            append("""response="$responseDigest", """)
            append("algorithm=${challenge.algorithm}")
            if (challenge.qop == "auth") {
                append(", qop=auth, nc=$nc, cnonce=\"$cnonce\"")
            }
            if (!challenge.opaque.isNullOrBlank()) {
                append(""", opaque="${challenge.opaque}"""")
            }
        }
    }

    fun registerRequestUri(account: SipAccount): String {
        val cleanDomain = account.domain.trim()
            .removePrefix("sip:")
            .removePrefix("sips:")
            .substringBefore("/")
        return if (account.port == 5060 || account.port == account.transport.defaultPort) {
            "sip:$cleanDomain"
        } else {
            "sip:$cleanDomain:${account.port}"
        }
    }

    fun buildRegister(
        account: SipAccount,
        localIp: String,
        localPort: Int,
        callId: String,
        cseq: Int,
        fromTag: String,
        expiresSec: Int,
        authHeader: String? = null
    ): String {
        val transportStr = account.transport.label
        val requestUri = registerRequestUri(account)
        val rawDisplay = account.displayName.replace("\"", "").trim()
        val fromHeaderValue = if (rawDisplay.isNotBlank() && rawDisplay != account.username) {
            "\"$rawDisplay\" <${account.aorUri}>"
        } else {
            "<${account.aorUri}>"
        }
        val branch = newBranch()
        val transportSuffix = if (account.transport == SipTransport.UDP) "" else ";transport=${transportStr.lowercase()}"
        val contactUri = "<sip:${account.username}@$localIp:$localPort$transportSuffix>"
        return buildString {
            append("REGISTER $requestUri SIP/2.0\r\n")
            append("Via: SIP/2.0/$transportStr $localIp:$localPort;rport;branch=$branch\r\n")
            append("Max-Forwards: 70\r\n")
            append("From: $fromHeaderValue;tag=$fromTag\r\n")
            append("To: $fromHeaderValue\r\n")
            append("Call-ID: $callId\r\n")
            append("CSeq: $cseq REGISTER\r\n")
            append("Contact: $contactUri;expires=$expiresSec\r\n")
            append("Expires: $expiresSec\r\n")
            append("Allow: INVITE, ACK, CANCEL, BYE, OPTIONS, INFO, REFER, NOTIFY, UPDATE, MESSAGE\r\n")
            append("User-Agent: PiPhone/1.0 (Android)\r\n")
            if (!authHeader.isNullOrBlank()) {
                append("$authHeader\r\n")
            }
            append("Content-Length: 0\r\n\r\n")
        }
    }

    fun buildOptions(
        account: SipAccount,
        localIp: String,
        localPort: Int,
        callId: String,
        cseq: Int
    ): String {
        val transportStr = account.transport.label
        val branch = newBranch()
        val tag = newTag()
        return buildString {
            append("OPTIONS sip:${account.domain} SIP/2.0\r\n")
            append("Via: SIP/2.0/$transportStr $localIp:$localPort;rport;branch=$branch\r\n")
            append("Max-Forwards: 70\r\n")
            append("From: <${account.aorUri}>;tag=$tag\r\n")
            append("To: <sip:${account.domain}>\r\n")
            append("Call-ID: $callId\r\n")
            append("CSeq: $cseq OPTIONS\r\n")
            append("User-Agent: PiPhone/1.0 (Android)\r\n")
            append("Content-Length: 0\r\n\r\n")
        }
    }

    fun buildMessage(
        account: SipAccount,
        targetUri: String,
        localIp: String,
        localPort: Int,
        callId: String,
        cseq: Int,
        fromTag: String,
        body: String,
        authHeader: String? = null
    ): String {
        val transportStr = account.transport.label
        val branch = newBranch()
        val rawDisplay = account.displayName.replace("\"", "").trim()
        val fromHeaderValue = if (rawDisplay.isNotBlank() && rawDisplay != account.username) {
            "\"$rawDisplay\" <${account.aorUri}>"
        } else {
            "<${account.aorUri}>"
        }
        val bodyBytes = body.toByteArray(Charsets.UTF_8)
        return buildString {
            append("MESSAGE $targetUri SIP/2.0\r\n")
            append("Via: SIP/2.0/$transportStr $localIp:$localPort;rport;branch=$branch\r\n")
            append("Max-Forwards: 70\r\n")
            append("From: $fromHeaderValue;tag=$fromTag\r\n")
            append("To: <$targetUri>\r\n")
            append("Call-ID: $callId\r\n")
            append("CSeq: $cseq MESSAGE\r\n")
            append("User-Agent: PiPhone/1.0 (Android)\r\n")
            if (!authHeader.isNullOrBlank()) {
                append("$authHeader\r\n")
            }
            append("Content-Type: text/plain; charset=UTF-8\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n\r\n")
            append(body)
        }
    }

    fun buildInvite(
        account: SipAccount,
        targetUri: String,
        localIp: String,
        localPort: Int,
        callId: String,
        cseq: Int,
        fromTag: String,
        sdpBody: String,
        authHeader: String? = null,
        branchOverride: String? = null
    ): String {
        val transportStr = account.transport.label
        val branch = branchOverride?.takeIf { it.isNotBlank() } ?: newBranch()
        val fromName = account.displayName.ifBlank { account.username }
        val transportSuffix = if (account.transport == SipTransport.UDP) "" else ";transport=${transportStr.lowercase()}"
        val contactUri = "<sip:${account.username}@$localIp:$localPort$transportSuffix>"
        val bodyBytes = sdpBody.toByteArray(Charsets.UTF_8)
        return buildString {
            append("INVITE $targetUri SIP/2.0\r\n")
            append("Via: SIP/2.0/$transportStr $localIp:$localPort;rport;branch=$branch\r\n")
            append("Max-Forwards: 70\r\n")
            append("From: \"$fromName\" <${account.aorUri}>;tag=$fromTag\r\n")
            append("To: <$targetUri>\r\n")
            append("Call-ID: $callId\r\n")
            append("CSeq: $cseq INVITE\r\n")
            append("Contact: $contactUri\r\n")
            append("Allow: INVITE, ACK, CANCEL, BYE, OPTIONS, INFO, REFER, NOTIFY, UPDATE, MESSAGE\r\n")
            append("Supported: replaces\r\n")
            append("User-Agent: PiPhone/1.0 (Android)\r\n")
            if (!authHeader.isNullOrBlank()) {
                append("$authHeader\r\n")
            }
            append("Content-Type: application/sdp\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n\r\n")
            append(sdpBody)
        }
    }

    fun buildReInvite(
        account: SipAccount,
        targetUri: String,
        localIp: String,
        localPort: Int,
        callId: String,
        cseq: Int,
        fromTag: String,
        toTag: String?,
        sdpBody: String,
        routeHeaders: List<String> = emptyList(),
        toUri: String = targetUri
    ): String {
        val transportStr = account.transport.label
        val branch = newBranch()
        val transportSuffix = if (account.transport == SipTransport.UDP) "" else ";transport=${transportStr.lowercase()}"
        val contactUri = "<sip:${account.username}@$localIp:$localPort$transportSuffix>"
        val toHeader = if (!toTag.isNullOrBlank()) "<$toUri>;tag=$toTag" else "<$toUri>"
        return buildString {
            append("INVITE $targetUri SIP/2.0\r\n")
            append("Via: SIP/2.0/$transportStr $localIp:$localPort;rport;branch=$branch\r\n")
            append("Max-Forwards: 70\r\n")
            routeHeaders.forEach { append("Route: $it\r\n") }
            append("From: <${account.aorUri}>;tag=$fromTag\r\n")
            append("To: $toHeader\r\n")
            append("Call-ID: $callId\r\n")
            append("CSeq: $cseq INVITE\r\n")
            append("Contact: $contactUri\r\n")
            append("Content-Type: application/sdp\r\n")
            append("Content-Length: ${sdpBody.toByteArray(Charsets.UTF_8).size}\r\n\r\n")
            append(sdpBody)
        }
    }

    fun buildAck(
        account: SipAccount,
        targetUri: String,
        localIp: String,
        localPort: Int,
        callId: String,
        cseq: Int,
        fromTag: String,
        toTag: String?,
        routeHeaders: List<String> = emptyList(),
        toUri: String = targetUri,
        branchOverride: String? = null
    ): String {
        val transportStr = account.transport.label
        val branch = branchOverride?.takeIf { it.isNotBlank() } ?: newBranch()
        val toHeader = if (!toTag.isNullOrBlank()) "<$toUri>;tag=$toTag" else "<$toUri>"
        return buildString {
            append("ACK $targetUri SIP/2.0\r\n")
            append("Via: SIP/2.0/$transportStr $localIp:$localPort;rport;branch=$branch\r\n")
            append("Max-Forwards: 70\r\n")
            routeHeaders.forEach { append("Route: $it\r\n") }
            append("From: <${account.aorUri}>;tag=$fromTag\r\n")
            append("To: $toHeader\r\n")
            append("Call-ID: $callId\r\n")
            append("CSeq: $cseq ACK\r\n")
            append("Content-Length: 0\r\n\r\n")
        }
    }

    fun buildInDialogRequest(
        method: String,
        account: SipAccount,
        targetUri: String,
        localIp: String,
        localPort: Int,
        callId: String,
        cseq: Int,
        fromTag: String,
        toTag: String?,
        extraHeaders: List<String> = emptyList(),
        contentType: String? = null,
        body: String = "",
        routeHeaders: List<String> = emptyList(),
        toUri: String = targetUri,
        branchOverride: String? = null
    ): String {
        val transportStr = account.transport.label
        val branch = branchOverride?.takeIf { it.isNotBlank() } ?: newBranch()
        val toHeader = if (!toTag.isNullOrBlank()) "<$toUri>;tag=$toTag" else "<$toUri>"
        val bodyBytes = body.toByteArray(Charsets.UTF_8)
        return buildString {
            append("$method $targetUri SIP/2.0\r\n")
            append("Via: SIP/2.0/$transportStr $localIp:$localPort;rport;branch=$branch\r\n")
            append("Max-Forwards: 70\r\n")
            routeHeaders.forEach { append("Route: $it\r\n") }
            append("From: <${account.aorUri}>;tag=$fromTag\r\n")
            append("To: $toHeader\r\n")
            append("Call-ID: $callId\r\n")
            append("CSeq: $cseq $method\r\n")
            extraHeaders.forEach { append("$it\r\n") }
            if (contentType != null && bodyBytes.isNotEmpty()) {
                append("Content-Type: $contentType\r\n")
            }
            append("Content-Length: ${bodyBytes.size}\r\n\r\n")
            if (bodyBytes.isNotEmpty()) append(body)
        }
    }

    fun buildResponse(
        request: ParsedSipMessage.Request,
        statusCode: Int,
        reasonPhrase: String,
        localIp: String,
        localPort: Int,
        transport: SipTransport,
        toTag: String?,
        contactUser: String? = null,
        sdpBody: String? = null
    ): String {
        val viaLines = request.allHeaders("via")
        val from = request.header("from").orEmpty()
        var to = request.header("to").orEmpty()
        if (!toTag.isNullOrBlank() && !to.contains("tag=", ignoreCase = true)) {
            to = "$to;tag=$toTag"
        }
        val callId = request.header("call-id").orEmpty()
        val cseq = request.header("cseq").orEmpty()
        val bodyBytes = sdpBody?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
        return buildString {
            append("SIP/2.0 $statusCode $reasonPhrase\r\n")
            viaLines.forEach { append("Via: $it\r\n") }
            append("From: $from\r\n")
            append("To: $to\r\n")
            append("Call-ID: $callId\r\n")
            append("CSeq: $cseq\r\n")
            if (!contactUser.isNullOrBlank()) {
                val transportSuffix = if (transport == SipTransport.UDP) "" else ";transport=${transport.label.lowercase()}"
                append("Contact: <sip:$contactUser@$localIp:$localPort$transportSuffix>\r\n")
            }
            if (sdpBody != null) {
                append("Content-Type: application/sdp\r\n")
            }
            append("Content-Length: ${bodyBytes.size}\r\n\r\n")
            if (sdpBody != null) append(sdpBody)
        }
    }

    fun buildSdpOffer(
        localIp: String,
        audioRtpPort: Int,
        audioCodecs: List<String>,
        includeVideo: Boolean,
        videoRtpPort: Int = 0,
        videoCodecs: List<String> = listOf("VP8", "H264"),
        onHold: Boolean = false
    ): String {
        val sessionId = System.currentTimeMillis() / 1000L
        val directionAttr = if (onHold) "a=sendonly" else "a=sendrecv"
        val payloadTypes = mutableListOf<String>()
        val rtpmaps = mutableListOf<String>()
        // Only advertise PCMU/PCMA because the RTP engine encodes/decodes G.711 directly
        audioCodecs.forEach { codec ->
            when (codec.uppercase()) {
                "PCMU" -> if (!payloadTypes.contains("0")) {
                    payloadTypes.add("0")
                    rtpmaps.add("a=rtpmap:0 PCMU/8000")
                }
                "PCMA" -> if (!payloadTypes.contains("8")) {
                    payloadTypes.add("8")
                    rtpmaps.add("a=rtpmap:8 PCMA/8000")
                }
            }
        }
        if (!payloadTypes.contains("0")) {
            payloadTypes.add("0")
            rtpmaps.add("a=rtpmap:0 PCMU/8000")
        }
        if (!payloadTypes.contains("8")) {
            payloadTypes.add("8")
            rtpmaps.add("a=rtpmap:8 PCMA/8000")
        }
        payloadTypes.add("101")
        rtpmaps.add("a=rtpmap:101 telephone-event/8000")
        rtpmaps.add("a=fmtp:101 0-16")

        return buildString {
            append("v=0\r\n")
            append("o=MySoftphone $sessionId $sessionId IN IP4 $localIp\r\n")
            append("s=MySoftphone Call\r\n")
            append("c=IN IP4 $localIp\r\n")
            append("t=0 0\r\n")
            append("m=audio $audioRtpPort RTP/AVP ${payloadTypes.joinToString(" ")}\r\n")
            rtpmaps.forEach { append("$it\r\n") }
            append("a=ptime:20\r\n")
            append("$directionAttr\r\n")
            if (includeVideo && videoRtpPort > 0) {
                val vPayloads = mutableListOf<String>()
                val vMaps = mutableListOf<String>()
                videoCodecs.forEach { vCodec ->
                    when (vCodec.uppercase()) {
                        "VP8" -> {
                            vPayloads.add("96")
                            vMaps.add("a=rtpmap:96 VP8/90000")
                        }
                        "H264" -> {
                            vPayloads.add("97")
                            vMaps.add("a=rtpmap:97 H264/90000")
                        }
                    }
                }
                if (vPayloads.isNotEmpty()) {
                    append("m=video $videoRtpPort RTP/AVP ${vPayloads.joinToString(" ")}\r\n")
                    vMaps.forEach { append("$it\r\n") }
                    append("$directionAttr\r\n")
                }
            }
        }
    }

    fun parseSdp(sdp: String): SdpMediaInfo? {
        val lines = sdp.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        var sessionIp: String? = null
        var audioIp: String? = null
        var audioPort = 0
        var videoPort: Int? = null
        var firstAudioPayload = 0
        var isSendOnly = false
        val rtpmaps = mutableMapOf<Int, String>()
        var section: String = "session"

        for (rawLine in lines) {
            val line = rawLine.trim()
            when {
                line.startsWith("c=IN IP4 ") -> {
                    val ip = line.removePrefix("c=IN IP4 ").substringBefore("/").trim()
                    if (section == "session") {
                        sessionIp = ip
                    } else if (section == "audio") {
                        audioIp = ip
                    }
                }
                line.startsWith("m=audio ") -> {
                    section = "audio"
                    val parts = line.split(Regex("\\s+"))
                    audioPort = parts.getOrNull(1)?.toIntOrNull() ?: 0
                    val payloads = parts.drop(3).mapNotNull { it.toIntOrNull() }
                    firstAudioPayload = payloads.firstOrNull { it == 0 || it == 8 }
                        ?: payloads.firstOrNull { it != 101 }
                        ?: 0
                }
                line.startsWith("m=video ") -> {
                    section = "video"
                    val port = line.split(Regex("\\s+")).getOrNull(1)?.toIntOrNull()
                    if (port != null && port > 0) videoPort = port
                }
                line.startsWith("m=") -> {
                    section = "other"
                }
                line.startsWith("a=rtpmap:") && section == "audio" -> {
                    val after = line.removePrefix("a=rtpmap:")
                    val pt = after.substringBefore(" ").toIntOrNull()
                    val codec = after.substringAfter(" ", "").trim()
                    if (pt != null && codec.isNotEmpty()) {
                        rtpmaps[pt] = codec
                    }
                }
                (line == "a=sendonly" || line == "a=inactive") && (section == "session" || section == "audio") -> {
                    isSendOnly = true
                }
            }
        }

        val ip = audioIp ?: sessionIp ?: return null
        if (audioPort <= 0) return null
        val codecName = rtpmaps[firstAudioPayload] ?: if (firstAudioPayload == 8) "PCMA/8000" else "PCMU/8000"
        return SdpMediaInfo(
            remoteIp = ip,
            audioPort = audioPort,
            codecPayloadType = firstAudioPayload,
            codecName = codecName,
            videoPort = videoPort,
            isSendOnly = isSendOnly
        )
    }

    fun normalizeTargetUri(input: String, defaultDomain: String): String {
        val trimmed = input.trim()
        return when {
            trimmed.startsWith("sip:", ignoreCase = true) ||
                trimmed.startsWith("sips:", ignoreCase = true) -> trimmed
            trimmed.contains("@") -> "sip:$trimmed"
            else -> "sip:$trimmed@$defaultDomain"
        }
    }

    fun extractTag(headerValue: String?): String? {
        if (headerValue.isNullOrBlank()) return null
        return Regex("""tag=([^;>\s]+)""", RegexOption.IGNORE_CASE)
            .find(headerValue)
            ?.groupValues
            ?.getOrNull(1)
    }

    fun extractUri(headerValue: String?): String? {
        if (headerValue.isNullOrBlank()) return null
        val bracketed = Regex("""<([^>]+)>""").find(headerValue)?.groupValues?.getOrNull(1)
        if (!bracketed.isNullOrBlank()) return bracketed
        return headerValue.substringBefore(";").trim().ifBlank { null }
    }

    fun extractDisplayName(headerValue: String?): String {
        if (headerValue.isNullOrBlank()) return "Unknown"
        val quoted = Regex(""""([^"]+)"""").find(headerValue)?.groupValues?.getOrNull(1)
        if (!quoted.isNullOrBlank()) return quoted
        val uri = extractUri(headerValue) ?: return headerValue
        return uri.removePrefix("sip:").removePrefix("sips:").substringBefore("@").ifBlank { uri }
    }

    private fun parseAuthParams(input: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        val regex = Regex("""([\w-]+)\s*=\s*("([^"]*)"|([^,\s]+))""")
        for (match in regex.findAll(input)) {
            val key = match.groupValues[1].lowercase()
            val value = match.groupValues[3].ifEmpty { match.groupValues[4] }
            result[key] = value
        }
        return result
    }

    private fun hashHex(input: String, algorithm: String): String {
        val bytes = MessageDigest.getInstance(algorithm).digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
