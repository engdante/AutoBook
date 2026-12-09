package com.audiobook.reader

import android.app.Application
import com.audiobook.reader.book.BookRepository
import com.audiobook.reader.export.ExportManager
import com.audiobook.reader.export.ExportService
import com.audiobook.reader.player.PlaybackService
import com.audiobook.reader.player.PlayerController
import com.audiobook.reader.player.Settings
import com.audiobook.reader.tts.ModelManager
import com.audiobook.reader.tts.PocketModel
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(this)
        Settings.init(this)
        ModelManager.init(this)
        BookRepository.init(this)
        PlayerController.init(this)
        PlaybackService.createChannel(this)
        PocketModel.init(this)
        com.audiobook.reader.tts.AsrModel.init(this)
        com.audiobook.reader.support.Tips.init(this)
        ExportManager.init(this)
        ExportService.createChannel(this)
        com.audiobook.reader.audio.Mp3Player.init(this)
    }
}
