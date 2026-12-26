package com.syncwatch.app

import org.json.JSONArray
import org.json.JSONObject

// 与服务端一致的协议消息
data class MemberInfo(
    val name: String,
    val state: String, // playing/paused/buffering
    val file: String = "",
    val duration: Double = 0.0,
    val size: Long = 0L,
    val fileHash: String = "",
    val fileMatch: String = "", // ok / mismatch / pending（服务端实时计算）
    val isHost: Boolean = false
)

/**
 * Issue #18：房间级片源校验状态，随 hello / members 下发。
 *  - host：当前房主昵称（只有房主能发送 roomConfig）
 *  - verifyMode："strict"（默认，哈希比对）/ "lenient"（仅时长相仿 ±2s）
 *  - refFile / refSize / refDuration / refHash：房间参考片源
 */
data class RoomVerifyState(
    val host: String = "",
    val verifyMode: String = "strict",
    val refFile: String = "",
    val refSize: Long = 0L,
    val refDuration: Double = 0.0,
    val refHash: String = ""
) {
    /** 房间是否已有参考片源。 */
    fun hasReference(): Boolean = refHash.isNotEmpty() || refDuration > 0.0

    /** 与服务端 refReadyForPlay 相同的可校验条件：有参考且（有哈希或有时长）。 */
    fun readyForPlay(): Boolean = hasReference()

    fun verifyModeLabel(): String = when (verifyMode) {
        "lenient" -> "仅校验时长"
        else -> "严格校验"
    }
}

object Protocol {
    /**
     * Issue #17：join 增加可选 action（"create" / "join" / null=自动重连）。
     * 房间名走 RoomCodeValidator.normalize（trim + ASCII a-z -> A-Z，保留汉字与数字），
     * 不再用 String.uppercase()（会把全角/非 ASCII 字符也改写）。
     * Issue #18：join 可选携带 verifyMode（仅建房时生效，缺省由服务端按 strict 处理）。
     */
    fun join(room: String?, name: String, password: String, action: String? = null, verifyMode: String? = null): String =
        JSONObject().apply {
            put("type", "join")
            val normalizedRoom = if (room.isNullOrBlank()) "" else RoomCodeValidator.normalize(room)
            if (normalizedRoom.isNotEmpty()) put("room", normalizedRoom)
            put("name", name.trim())
            put("password", password)
            if (!action.isNullOrBlank()) put("action", action)
            if (!verifyMode.isNullOrBlank()) put("verifyMode", verifyMode)
        }.toString()

    fun play(pos: Double, rate: Float) = JSONObject().apply {
        put("type", "play"); put("position", pos); put("rate", rate.toDouble())
    }.toString()

    fun pause(pos: Double) = JSONObject().apply {
        put("type", "pause"); put("position", pos)
    }.toString()

    fun seek(pos: Double) = JSONObject().apply {
        put("type", "seek"); put("position", pos)
    }.toString()

    fun heartbeat(pos: Double, rate: Float) = JSONObject().apply {
        put("type", "heartbeat"); put("position", pos); put("rate", rate.toDouble())
    }.toString()

    fun memberState(state: String) = JSONObject().apply {
        put("type", "memberState"); put("state", state)
    }.toString()

    /**
     * Issue #18：fileInfo 携带 size（>0 时）与 fileHash（非空时）。
     * fileHash 为 Quick Hash（64 位小写十六进制），用于严格校验。
     */
    fun fileInfo(file: String, duration: Double, size: Long = 0L, fileHash: String = "") = JSONObject().apply {
        put("type", "fileInfo")
        put("file", file)
        put("duration", duration)
        if (size > 0L) put("size", size)
        if (fileHash.isNotEmpty()) put("fileHash", fileHash)
    }.toString()

    /** Issue #18：仅房主可发送，修改房间校验模式（strict / lenient）。 */
    fun roomConfig(verifyMode: String) = JSONObject().apply {
        put("type", "roomConfig")
        put("verifyMode", verifyMode)
    }.toString()

    fun leave() = JSONObject().apply { put("type", "leave") }.toString()

    fun parseMembers(arr: JSONArray?): List<MemberInfo> {
        val list = mutableListOf<MemberInfo>()
        arr ?: return list
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            list.add(MemberInfo(
                o.optString("name"),
                o.optString("state", "paused"),
                o.optString("file", ""),
                o.optDouble("duration", 0.0),
                o.optLong("size", 0L),
                o.optString("fileHash", ""),
                o.optString("fileMatch", ""),
                o.optBoolean("isHost", false)
            ))
        }
        return list
    }

    /** Issue #18：解析 hello / members 携带的房主、校验模式与参考片源。 */
    fun parseRoomVerifyState(o: JSONObject): RoomVerifyState = RoomVerifyState(
        host = o.optString("host", ""),
        verifyMode = o.optString("verifyMode", "strict").ifBlank { "strict" },
        refFile = o.optString("refFile", ""),
        refSize = o.optLong("refSize", 0L),
        refDuration = o.optDouble("refDuration", 0.0),
        refHash = o.optString("refHash", "")
    )
}
