package cz.mesal.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [Person::class, Identity::class, Message::class], version = 1, exportSchema = false)
abstract class MesalDatabase : RoomDatabase() {
    abstract fun dao(): MesalDao

    companion object {
        @Volatile private var instance: MesalDatabase? = null

        fun get(context: Context): MesalDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(context.applicationContext, MesalDatabase::class.java, "mesal.db")
                    .build().also { instance = it }
            }
    }
}
