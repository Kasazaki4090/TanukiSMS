package io.github.tanukisms.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [SmsEventEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class TanukiDatabase : RoomDatabase() {
    abstract fun smsEventDao(): SmsEventDao

    companion object {
        fun create(context: Context): TanukiDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                TanukiDatabase::class.java,
                "tanukisms.db",
            ).build()
    }
}
