package com.shan.labelscan

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** Một cuộn đã quét. Lot No là duy nhất: quét lại cùng lot sẽ báo trùng. */
@Entity(tableName = "rolls", indices = [Index(value = ["lot"], unique = true)])
data class Roll(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val item: String,        // Tên sản phẩm
    val lot: String,         // Lot No
    val thickness: Int,      // Độ dày (µm)
    val width: Int,          // Chiều rộng (mm)
    val length: Int,         // Chiều dài (m)
    val scannedAt: Long = System.currentTimeMillis(),
    val synced: Boolean = false,                      // đã đồng bộ lên Google Sheet
    @ColumnInfo(defaultValue = "''") val device: String = "",   // máy đã quét
    @ColumnInfo(defaultValue = "0") val deleted: Boolean = false // đã xoá, chờ xoá trên Sheet
)

@Dao
interface RollDao {
    /** Thêm mới hoặc thay bản cũ cùng Lot No. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(r: Roll): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(r: Roll): Long

    @Update
    suspend fun update(r: Roll)

    @Query("SELECT * FROM rolls WHERE deleted = 0 ORDER BY scannedAt DESC")
    fun all(): Flow<List<Roll>>

    @Query("SELECT * FROM rolls")
    suspend fun everything(): List<Roll>

    @Query("SELECT * FROM rolls WHERE synced = 0")
    suspend fun unsynced(): List<Roll>

    @Query("UPDATE rolls SET synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)

    @Query("DELETE FROM rolls WHERE id IN (:ids)")
    suspend fun deleteIds(ids: List<Long>)

    @Query("UPDATE rolls SET deleted = 1, synced = 0 WHERE id = :id")
    suspend fun markDeleted(id: Long)

    /** Đổi sang Sheet khác -> đẩy lại toàn bộ. */
    @Query("UPDATE rolls SET synced = 0 WHERE deleted = 0")
    suspend fun unsyncAll()
}

private val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE rolls ADD COLUMN device TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE rolls ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0")
    }
}

@Database(entities = [Roll::class], version = 2, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): RollDao

    companion object {
        @Volatile private var inst: AppDb? = null
        fun get(c: Context): AppDb = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(c.applicationContext, AppDb::class.java, "labelscan.db")
                .addMigrations(MIGRATION_1_2)
                .build().also { inst = it }
        }
    }
}
