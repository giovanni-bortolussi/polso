# Polso

**Your personal coach for sleep, heart and training, right on your Android phone.**

Your health data is spread across many apps: sleep in one, runs in another, weight in a third.
Each app only sees its own part, and none of them tells you what to *do* with it.

Polso is a free Android app that puts it all together:

1. **Connect many sources.** Polso reads from all the apps you already use (WHOOP, Garmin, a smart scale and more).
   For now it does this through Health Connect, Android's shared health data store.
2. **Combine them.** Sleep, heart rate, breathing, workouts and weight end up in one place, compared with your normal and your goal.
3. **Ask the AI you choose.** An AI coach looks at all of it together and gives you insights and a plan for today.
   For now you can use Claude (with your own API key) or Gemini Nano (runs on the phone itself).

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
      Ask about the day's note ("can I do the 17 km today?") and get an answer that takes your data into account.
      Each message shows the time it was sent, and answers can include a small chart.
    </td>
  </tr>
  <tr>
    <td align="center"><img src="docs/images/coach.png" width="160" alt="The coach's note for today"></td>
    <td align="center"><img src="docs/images/chat.png" width="160" alt="Chat with the coach"></td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <b>Trends</b><br>
      One point a day over the last 14 days, in clear charts. Green when a line gets better, red when it gets worse,
      grey when nothing is changing.
    </td>
    <td width="50%" valign="top">
      <b>Weekly plan</b><br>
      The coach plans your coming days around your goal (for example 25 km a week) and only proposes changes:
      you decide. You can add your own sessions too.
    </td>
  </tr>
  <tr>
    <td align="center"><img src="docs/images/trends.png" width="160" alt="Trends screen"></td>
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
      Pick your coach (Claude or Gemini Nano), turn the morning note on or off, and see exactly what the AI sees.
      Export or delete everything in one place.
    </td>
  </tr>
  <tr>
    <td align="center"><img src="docs/images/coach-swipe.gif" width="160" alt="Swiping between days on the Coach screen"></td>
    <td align="center"><img src="docs/images/settings.png" width="160" alt="Settings screen"></td>
  </tr>
  <tr>
    <td colspan="2" valign="top">
      <b>Home screen widget</b><br>
      Today's advice, your key numbers and your km this week, in the colours of your wallpaper. Tap it to open today's note.
    </td>
  </tr>
  <tr>
    <td colspan="2" align="center"><img src="docs/images/widget.png" width="300" alt="Polso widget"></td>
  </tr>
</table>

> The images use sample data, not a real person's data.

## Your data stays yours

- **Everything stays on your phone.** Polso has no server and no account to create.
- **Everything is encrypted.** Notes, chats and your API key are protected by the phone's safe (Android Keystore).
- **Nothing leaves without you.** With Claude, data leaves the phone only for the coach: when you ask something, and for the
  morning note if you leave it on (Settings → Morning note). Settings → Privacy shows what the AI sees and your recent requests.
- **You choose the coach:**
  - **Claude**, with your own Anthropic API key: your data goes only to Anthropic, never to anyone else.
  - **Gemini Nano**, which runs entirely on the phone: your data never leaves it.
- Polso only **reads** from Health Connect: it never writes or changes your health data.

## Install in 3 steps

1. On your Android phone, open the [latest release](https://github.com/giovanni-bortolussi/polso/releases/latest)
   and download the `Polso-<version>.apk` file.
2. Open the downloaded file. The first time, Android asks you to allow installing apps from your browser: allow it.
3. Open Polso and let it read your data from Health Connect.

**Automatic updates (recommended):** install [Obtainium](https://obtainium.imranr.dev/), tap "Add app" and paste
`https://github.com/giovanni-bortolussi/polso`. Obtainium tells you when a new version is out and installs it for you.
Updates keep all your data.

## What you need

- A phone with **Android 10 or newer**, with **Health Connect**.
- An app that writes your data to Health Connect, for example **WHOOP**, **Garmin Connect** or a smart scale.
- For the coach, one of these:
  - a **Claude API key** (create one at [console.anthropic.com](https://console.anthropic.com/); you pay for what you use);
  - a phone that supports **Gemini Nano**, for example a **Pixel 9** or newer.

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
