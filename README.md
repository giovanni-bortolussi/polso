# Polso

**Your personal coach for sleep, heart and training, right on your Android phone.**

Your health data is spread across apps: your nights in WHOOP, your runs in Garmin.
Each app only sees its own part, and none of them tells you what to *do* with it.

Polso is a free Android app that puts it all together:

1. **Connect your watches.** Polso reads your nights from WHOOP and your runs from Garmin, straight from their own services
   with your own keys. The first time it brings the last 9 months.
2. **Combine them.** Sleep, HRV, recovery, strain and every run end up in one clean place on your phone,
   compared with your normal and your goal.
3. **Ask Claude.** An AI coach starts from a summary of all of it, looks up more when it needs to (an old run, km by km;
   three months of sleep) and answers in plain words, with a chart when a picture helps. It uses your own Claude API key.

Everything stays on your phone, and nothing is sent anywhere unless the coach is on.

<p align="center">
  <img src="docs/images/hero.png" width="420" alt="Polso's Coach screen and widget, in light and dark theme">
</p>

## What it does today

<table>
  <tr>
    <td width="50%" valign="top">
      <b>A coach note every day</b><br>
      Every morning, a short note: what to do today and why, based on how you slept and how your week is going.
      It arrives by itself as soon as your watch sends last night's sleep (between 7 and 10), with a notification
      on the lock screen. A small line under each note says which AI wrote it.
    </td>
    <td width="50%" valign="top">
      <b>Chat with the coach</b><br>
      Ask about the day's note ("can I do the 17 km today?") or about the last months ("is my pace improving?").
      The coach looks things up in your data, says what it looked at, and can draw a chart under its answer.
    </td>
  </tr>
  <tr>
    <td align="center"><img src="docs/images/coach.png" width="160" alt="The coach's note for today"></td>
    <td align="center"><img src="docs/images/chat.png" width="160" alt="Chat with the coach"></td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <b>Charts when you ask</b><br>
      There is no fixed dashboard. Ask "show me my sleep since summer" or "heart rate on my last run" and the coach
      draws that chart in the chat, from the data on your phone.
    </td>
    <td width="50%" valign="top">
      <b>Weekly plan</b><br>
      The coach plans your coming days around your goal (for example 25 km a week) and only proposes changes:
      you decide. You can add your own sessions too.
    </td>
  </tr>
  <tr>
    <td align="center"></td>
    <td align="center"><img src="docs/images/plan.png" width="160" alt="Plan for a day of the week"></td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <b>Swipe between days</b><br>
      Swipe left and right to read past days again or look at the days ahead.
      A small dot under a day means there is something there, orange when the coach wants you to look.
    </td>
    <td width="50%" valign="top">
      <b>Simple settings</b><br>
      Connect WHOOP and Garmin, add your Claude key, turn the morning note on or off, and see exactly what the AI sees
      and what it looked up. Delete everything in one place.
    </td>
  </tr>
  <tr>
    <td align="center"><img src="docs/images/coach-swipe.gif" width="160" alt="Swiping between days on the Coach screen"></td>
    <td align="center"><img src="docs/images/settings.png" width="160" alt="Settings screen"></td>
  </tr>
  <tr>
    <td colspan="2" valign="top">
      <b>Home screen widget</b><br>
      Your recovery for the week and last night's key numbers, each with a small line of its last 7 nights, in the colours of your wallpaper.
    </td>
  </tr>
  <tr>
    <td colspan="2" align="center"><img src="docs/images/widget.png" width="300" alt="Polso widget"></td>
  </tr>
  <tr>
    <td colspan="2" valign="top">
      <b>Your day: the Agenda (from the Ritmo app)</b><br>
      Turn it on in Settings → Agenda and choose a calendar for each part: the phase of the day (with the time left),
      birthdays (from Google Contacts), all-day events and your events. You get a card on Today and a second widget,
      <i>Ritmo</i>, that updates by itself when your calendar changes. Off by default.
    </td>
  </tr>
</table>

Polso speaks English, and Italian when your phone is set to Italian (the coach too). You can also pick the language for
Polso alone in the phone's settings (Apps → Polso → Language).

> The images use sample data, not a real person's data.

## Your data stays yours

- **Everything stays on your phone.** Polso has no server and no account to create.
- **Everything is encrypted.** Notes, chats, your API key and the records from WHOOP and Garmin are protected by the
  phone's safe (Android Keystore). The tables built from them, which make the app quick, sit in Polso's private storage:
  the phone encrypts it, other apps cannot read it, and it is left out of backups.
- **Nothing leaves without you.** Data leaves the phone only for the coach: when you ask something, and for the
  morning note if you leave it on (Settings → Morning note). The coach gets a summary, plus only the rows it asks for.
  Settings → Privacy shows what the AI sees, what it looked up and your recent requests.
- **Your own keys.** The coach is Claude, with your own Anthropic API key: your data goes only to Anthropic, never to anyone else.
  WHOOP and Garmin are read with your own WHOOP developer app and your own Garmin key: nothing goes through a Polso server.
- **Your calendars stay on the phone.** The Agenda asks to read your calendars only when you turn it on (and your contacts
  only if you choose birthdays from them); turning it off gives the permissions back. Events are read each time and never
  saved. The coach sees today's agenda only if you turn on "Coach can read my agenda" (off by default).
- Polso only **reads** from WHOOP and Garmin: it never writes or changes anything there. Where you ran is not kept.

## Install in 3 steps

1. On your Android phone, open the [latest release](https://github.com/giovanni-bortolussi/polso/releases/latest)
   and download the `Polso-<version>.apk` file.
2. Open the downloaded file. The first time, Android asks you to allow installing apps from your browser: allow it.
3. Open Polso, then connect WHOOP and Garmin and add your Claude key in Settings.

**Automatic updates (recommended):** install [Obtainium](https://obtainium.imranr.dev/), tap "Add app" and paste
`https://github.com/giovanni-bortolussi/polso`. Obtainium tells you when a new version is out and installs it for you.
Updates keep all your data.

## What you need

- A phone with **Android 10 or newer**.
- A **WHOOP** strap, a **Garmin** watch, or both. Settings walks you through connecting each one
  (a free WHOOP developer app; a Garmin Personal API key).
- For the coach, a **Claude API key** (create one at [console.anthropic.com](https://console.anthropic.com/); you pay for what you use).

## Not a medical device

Polso is a fitness and wellbeing app. It does not diagnose anything, does not predict illness and does not replace a doctor.
If something doesn't feel right, ask a doctor.

## Coming next

- Have an idea or found a problem? [Tell us here](https://github.com/giovanni-bortolussi/polso/issues).

## License

Polso is free software, released under the [GNU General Public License v3.0](LICENSE).
You can use, study, change and share it. If you share a changed version, it must stay open source under the same license.

---

Want to build the app or publish a new version? Read [docs/DEVELOPING.md](docs/DEVELOPING.md).
