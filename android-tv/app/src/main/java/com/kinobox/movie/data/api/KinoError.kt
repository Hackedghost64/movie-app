package com.kinobox.movie.data.api

enum class KinoErrorCode(val code: String) {
    ERR_NET_OFFLINE("ERR_NET_OFFLINE"),
    ERR_NET_TIMEOUT("ERR_NET_TIMEOUT"),
    ERR_API_HTTP("ERR_API_HTTP"),
    ERR_AUTH_401("ERR_AUTH_401"),
    ERR_JSON_PARSE("ERR_JSON_PARSE"),
    ERR_STREAM_NOT_FOUND("ERR_STREAM_NOT_FOUND"),
    ERR_DECOY_ONLY("ERR_DECOY_ONLY"),
    ERR_CDN_429("ERR_CDN_429"),
    ERR_CDN_403("ERR_CDN_403"),
    ERR_MANIFEST_PARSE("ERR_MANIFEST_PARSE"),
    ERR_PLAYER_CODEC("ERR_PLAYER_CODEC"),
    ERR_STORAGE_IO("ERR_STORAGE_IO")
}

class KinoException(
    val errorCode: KinoErrorCode,
    override val message: String,
    cause: Throwable? = null
) : Exception("[${errorCode.code}] $message", cause) {
    val displayMessage: String get() = "${errorCode.code}: $message"
}
