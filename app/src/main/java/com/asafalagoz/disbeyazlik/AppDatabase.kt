package com.asafalagoz.disbeyazlik

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [AnalizSonucu::class], version = 1)
abstract class AppDatabase : RoomDatabase() {
    abstract fun analizDao(): AnalizDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "dis_sagligi_database" // Veri tabanı dosya adı
                ).build()
                INSTANCE = instance
                instance
            }
        }
    }
}