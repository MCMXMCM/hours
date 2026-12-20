package com.matthewmccarty.neumes.app

import android.app.Application
import com.matthewmccarty.neumes.cantor.ChantPlaybackController
import com.matthewmccarty.neumes.design.HoursFonts
import com.matthewmccarty.neumes.model.AppModel
import com.matthewmccarty.neumes.model.Editions
import com.matthewmccarty.neumes.model.Preferences
import com.matthewmccarty.neumes.widget.HoursWidgetUpdates
import kotlinx.coroutines.MainScope

/** What the app holds for as long as it runs: its editions and its model, as NeumesApp.swift sets them up. */
class HoursApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        HoursFonts.install(assets)
    }

    val editions: Editions by lazy { Editions(this) }

    val preferences: Preferences by lazy { Preferences(this) }

    /** The app's state, made when its window first opens and kept while the app runs. */
    val model: AppModel by lazy {
        AppModel(editions, preferences, MainScope(), reloadWidgets = { HoursWidgetUpdates.updateAll(this) }).also { it.start() }
    }

    /** The cantor guide, which sings the Office's chant note by note. */
    val cantorGuide: ChantPlaybackController by lazy { ChantPlaybackController(this) }
}
