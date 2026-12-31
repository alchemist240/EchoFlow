package com.kshitijai.echoflow.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        PendingCaptureEntity::class,
        LocalMediaMapEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class EchoFlowDatabase : RoomDatabase() {
    abstract fun pendingCaptureDao(): PendingCaptureDao
    abstract fun localMediaMapDao(): LocalMediaMapDao

    companion object {
        @Volatile
        private var INSTANCE: EchoFlowDatabase? = null

        fun getInstance(context: Context): EchoFlowDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    EchoFlowDatabase::class.java,
                    "echoflow.db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
