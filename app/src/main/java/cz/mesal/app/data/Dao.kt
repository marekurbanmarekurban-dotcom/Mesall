package cz.mesal.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MesalDao {
    // --- osoby ---
    @Insert
    suspend fun insertPerson(p: Person): Long

    @Query("SELECT * FROM person WHERE id = :id")
    suspend fun person(id: Long): Person?

    @Query("SELECT * FROM person ORDER BY name COLLATE NOCASE")
    suspend fun allPersons(): List<Person>

    @Query("UPDATE person SET name = :name WHERE id = :id")
    suspend fun renamePerson(id: Long, name: String)

    @Query(
        """
        SELECT p.id, p.name,
               MAX(m.timestamp) AS lastTimestamp,
               (SELECT m2.text FROM message m2 JOIN identity i2 ON i2.id = m2.identityId
                 WHERE i2.personId = p.id ORDER BY m2.timestamp DESC LIMIT 1) AS lastText,
               (SELECT m3.channel FROM message m3 JOIN identity i3 ON i3.id = m3.identityId
                 WHERE i3.personId = p.id ORDER BY m3.timestamp DESC LIMIT 1) AS lastChannel,
               COUNT(m.id) AS messageCount
        FROM person p
        LEFT JOIN identity i ON i.personId = p.id
        LEFT JOIN message m ON m.identityId = i.id
        GROUP BY p.id
        ORDER BY (lastTimestamp IS NULL), lastTimestamp DESC, p.name COLLATE NOCASE
        """
    )
    fun personSummaries(): Flow<List<PersonSummary>>

    // --- identity ---
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIdentity(i: Identity): Long

    @Query("SELECT * FROM identity WHERE channel = :channel AND `key` = :key")
    suspend fun identity(channel: Channel, key: String): Identity?

    /** Hledá stejný klíč v libovolném kanálu (např. e-mail z kontaktů ↔ e-mail z Gmailu). */
    @Query("SELECT * FROM identity WHERE `key` = :key AND personId IS NOT NULL LIMIT 1")
    suspend fun assignedIdentityByKey(key: String): Identity?

    @Query("SELECT * FROM identity WHERE personId = :personId ORDER BY channel")
    fun identitiesOf(personId: Long): Flow<List<Identity>>

    @Query("UPDATE identity SET personId = :personId WHERE id = :identityId")
    suspend fun assign(identityId: Long, personId: Long?)

    @Query(
        """
        SELECT i.id, i.channel, i.display, COUNT(m.id) AS messageCount
        FROM identity i LEFT JOIN message m ON m.identityId = i.id
        WHERE i.personId IS NULL
        GROUP BY i.id
        HAVING messageCount > 0
        ORDER BY messageCount DESC
        """
    )
    fun unassigned(): Flow<List<UnassignedIdentity>>

    @Query("UPDATE identity SET personId = :into WHERE personId = :from")
    suspend fun moveIdentities(from: Long, into: Long)

    @Query("DELETE FROM person WHERE id = :id")
    suspend fun deletePerson(id: Long)

    // --- zprávy ---
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMessage(m: Message): Long

    @Query(
        """
        SELECT m.* FROM message m JOIN identity i ON i.id = m.identityId
        WHERE i.personId = :personId
        ORDER BY m.timestamp ASC
        """
    )
    fun messagesOf(personId: Long): Flow<List<Message>>

    // --- přílohy ---
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAttachment(a: Attachment): Long

    @Query(
        """
        SELECT a.* FROM attachment a
        JOIN message m ON m.sourceKey = a.messageKey
        JOIN identity i ON i.id = m.identityId
        WHERE i.personId = :personId
        """
    )
    fun attachmentsOf(personId: Long): Flow<List<Attachment>>
}
