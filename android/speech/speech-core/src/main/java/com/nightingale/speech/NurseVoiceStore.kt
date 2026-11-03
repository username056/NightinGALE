package com.nightingale.speech

import android.content.Context
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * 간호사 음성 등록 임베딩 저장소. 앱 내부 저장소(백업 제외)에만 둔다. 서버로 보내지 않는다.
 *
 * - 임베딩은 만든 모델과 함께 저장한다. 다른 모델의 임베딩과는 비교할 수 없어 모델이 다르면 없는 것으로 본다
 * - 등록 음성 원본은 임베딩을 만든 뒤 지운다 ([SpeechProcessor.enrollNurse])
 */
class NurseVoiceStore(private val dir: File) {
    constructor(context: Context) : this(File(context.noBackupFilesDir, "speech/nurse"))

    private fun file(nurseId: String): File {
        require(nurseId.matches(Regex("[A-Za-z0-9_-]{1,64}"))) { "nurseId 는 영문·숫자·_- 만" }
        return File(dir, "$nurseId.emb")
    }

    fun save(nurseId: String, model: EmbeddingModel, embedding: FloatArray) {
        dir.mkdirs()
        val tmp = File(dir, "$nurseId.tmp")
        DataOutputStream(tmp.outputStream().buffered()).use { out ->
            out.writeUTF(model.name)
            out.writeInt(embedding.size)
            embedding.forEach(out::writeFloat)
        }
        if (!tmp.renameTo(file(nurseId))) {
            file(nurseId).delete()
            check(tmp.renameTo(file(nurseId))) { "등록 저장 실패" }
        }
    }

    /** 등록이 없거나 다른 모델로 만든 것이면 null. */
    fun load(nurseId: String, model: EmbeddingModel): FloatArray? {
        val f = file(nurseId)
        if (!f.exists()) return null
        return DataInputStream(f.inputStream().buffered()).use { inp ->
            if (inp.readUTF() != model.name) return null
            FloatArray(inp.readInt()) { inp.readFloat() }
        }
    }

    fun delete(nurseId: String): Boolean = file(nurseId).delete()

    fun enrolledIds(): List<String> =
        dir.listFiles { f -> f.name.endsWith(".emb") }.orEmpty().map { it.name.removeSuffix(".emb") }.sorted()
}
