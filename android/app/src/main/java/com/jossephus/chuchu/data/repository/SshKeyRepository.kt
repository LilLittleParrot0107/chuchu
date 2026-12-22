package com.jossephus.chuchu.data.repository

import com.jossephus.chuchu.data.db.SshKeyDao
import com.jossephus.chuchu.model.SshKey
import com.jossephus.chuchu.service.ssh.normalizePemPrivateKey
import kotlinx.coroutines.flow.Flow

class SshKeyRepository(
    private val dao: SshKeyDao,
) {
    fun observeAll(): Flow<List<SshKey>> = dao.observeAll()

    suspend fun getById(id: Long): SshKey? = dao.getById(id)

    suspend fun insert(key: SshKey): Long =
        dao.insert(key.copy(privateKeyPem = normalizePemPrivateKey(key.privateKeyPem)))

    suspend fun deleteById(id: Long) = dao.deleteById(id)
}
