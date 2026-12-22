package com.universal.iptv.core.database

import android.content.Context
import androidx.room.Room

fun createAppDatabase(context: Context, name: String = AppDatabase.NAME): AppDatabase =
    Room.databaseBuilder<AppDatabase>(
        context = context.applicationContext,
        name = name
    ).build()
