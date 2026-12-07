package cz.mesal.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [Person::class, Identity::class, Message::class, Attachment::class], version = 2, exportSchema = false)
abstract class MesalDatabase : RoomDatabase() {
    abstract fun dao(): MesalDao

    companion object {
        /** v0.2: přibyla tabulka příloh. Stávající zprávy zůstávají. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `attachment` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`messageKey` TEXT NOT NULL, `kind` TEXT NOT NULL, `name` TEXT NOT NULL, `mime` TEXT, " +
                        "`size` INTEGER NOT NULL, `uri` TEXT)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_attachment_messageKey` ON `attachment` (`messageKey`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_attachment_messageKey_name` ON `attachment` (`messageKey`, `name`)")
            }
        }

        @Volatile private var instance: MesalDatabase? = null

        fun get(context: Context): MesalDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(context.applicationContext, MesalDatabase::class.java, "mesal.db")
                    .addMigrations(MIGRATION_1_2)
                    .build().also { instance = it }
            }
    }
}
