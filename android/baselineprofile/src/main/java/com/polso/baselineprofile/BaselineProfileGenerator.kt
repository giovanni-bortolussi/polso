package com.polso.baselineprofile

import android.content.Intent
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Walks Polso the way a person does every day: open it, look at Coach, open Trends, go back, open Settings, go back.
 * It uses the sample data ("demo"), so it needs no Health Connect permissions or Claude key.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(packageName = "com.polso.app", includeInStartupProfile = true) {
        pressHome()
        startActivityAndWait(Intent().setClassName("com.polso.app", "com.polso.app.MainActivity").putExtra("demo", true))
        device.wait(Until.hasObject(By.desc("Trends")), 15_000)
        device.findObject(By.desc("Trends"))?.click()
        device.wait(Until.hasObject(By.text("What's moving")), 5_000)
        device.waitForIdle()
        device.pressBack()
        device.wait(Until.hasObject(By.desc("Settings")), 5_000)
        device.findObject(By.desc("Settings"))?.click()
        device.wait(Until.hasObject(By.text("Privacy and your data")), 5_000)
        device.waitForIdle()
        device.pressBack()
        device.waitForIdle()
    }
}
