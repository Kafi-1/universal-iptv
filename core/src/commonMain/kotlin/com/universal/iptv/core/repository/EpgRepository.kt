package com.universal.iptv.core.repository

import androidx.room.withTransaction
import com.universal.iptv.core.database.AppDatabase
import com.universal.iptv.core.database.EpgChannelEntity
import com.universal.iptv.core.database.EpgProgramEntity
import com.universal.iptv.core.model.EpgDocument
import com.universal.iptv.core.model.ProviderException
import com.universal.iptv.core.model.XmltvParser
import com.universal.iptv.core.nowMillis
import kotlinx.coroutines.flow.Flow

class EpgRepository(
    private val db: AppDatabase,
    private val playlists: PlaylistRepository
) {
    fun observePrograms(fromMs: Long, toMs: Long): Flow<List<EpgProgramEntity>> =
        db.epgDao().observeProgramsInRange(fromMs, toMs)

    suspend fun currentProgram(tvgId: String, now: Long = nowMillis()): EpgProgramEntity? =
        db.epgDao().currentProgram(tvgId, now)

    suspend fun nextProgram(tvgId: String, now: Long = nowMillis()): EpgProgramEntity? =
        db.epgDao().nextProgram(tvgId, now)

    suspend fun search(query: String, now: Long = nowMillis()): List<EpgProgramEntity> =
        if (query.isBlank()) emptyList() else db.epgDao().search(query.trim(), now)

    suspend fun channelCount(): Int = db.epgDao().channelCount()

    suspend fun channelNames(): Map<String, String> =
        db.epgDao().getChannels().associate { it.tvgId to it.name }

    suspend fun programsForChannel(tvgId: String, fromMs: Long, toMs: Long): List<EpgProgramEntity> =
        db.epgDao().programsForChannel(tvgId, fromMs, toMs)

    suspend fun programCount(): Int = db.epgDao().count()

    suspend fun maxEndMs(): Long? = db.epgDao().maxEndMs()

    /** Downloads the guide for a playlist (provider EPG or explicit EPG URL) and replaces the cache. */
    suspend fun refresh(playlistId: Long, onProgress: (Int) -> Unit = {}): Int {
        val doc = playlists.fetchEpgDocument(playlistId, onProgress) ?: return 0
        store(doc)
        return doc.programs.size
    }

    suspend fun importXml(xml: String, onProgress: ((Int) -> Unit)? = null): Int {
        if (!xml.contains("<tv", ignoreCase = true)) throw ProviderException("File is not an XMLTV guide")
        val doc = XmltvParser.parse(xml, onProgress)
        store(doc)
        return doc.programs.size
    }

    suspend fun store(doc: EpgDocument) {
        db.withTransaction {
            db.epgDao().clearPrograms()
            db.epgDao().clearChannels()
            if (doc.channels.isNotEmpty()) {
                db.epgDao().insertChannels(
                    doc.channels.map { EpgChannelEntity(it.id, it.name, it.iconUrl) }
                )
            }
            doc.programs.chunked(500).forEach { chunk ->
                db.epgDao().insertPrograms(
                    chunk.map { p ->
                        EpgProgramEntity(
                            tvgId = p.channelId,
                            startMs = p.startMs,
                            endMs = p.endMs,
                            title = p.title,
                            description = p.description,
                            category = p.category
                        )
                    }
                )
            }
        }
    }

    suspend fun clear() {
        db.withTransaction {
            db.epgDao().clearPrograms()
            db.epgDao().clearChannels()
        }
    }
}
