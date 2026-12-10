package com.polso.app

import android.app.Application

/** Joins the features once, when the app starts: the coach and the morning note can then read the agenda (if allowed). */
class PolsoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AgendaSlot.installed = RitmoAgenda
    }
}
