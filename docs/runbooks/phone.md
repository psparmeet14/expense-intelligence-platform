# The app on your Mac and iPhone (Phase 13.4 part B)

A copy of the app runs on the Mac all the time and starts when you log in. Tailscale, a private network
between your own devices, brings it to the phone. Nothing is open to the internet.

## Setting it up, once

Merge the pull request first, and keep the hourly backup on ([move-over.md](move-over.md)).

**1. A neutral name for the Mac.** System Settings → General → About → **Name**, for example
`home-mac`. The secure address puts this name on a public list of certificates; only the name, never
your data. Check that Tailscale shows it too, before step 5:

```bash
tailscale status
```

If it still shows the old name, change it on the *Machines* page at login.tailscale.com: ⋯ → Edit machine
name.

**2. Tailscale on both devices.** The *standalone* version on the Mac (tailscale.com/download), the App
Store one on the iPhone, signed in with the same account. In the iPhone app, turn on **VPN On Demand**, so
it's connected whenever you need it.

**3. The database starts with the Mac.** Docker Desktop → Settings → General → **Start Docker Desktop when
you sign in**. Then bring the database's own settings up to date. This restarts it; the data stays:

```bash
./db/backup.sh
```

```bash
docker compose up -d
```

**4. Install the app.** Run this one in the project's folder, because a new Terminal window opens in your
home folder: `cd` to it first, or type the file's whole path. It asks you to choose a password. Nothing
shows while you type. Use one you don't use anywhere else, and save it in your password manager.

```bash
./deploy/mac/install.sh
```

**5. The private address.** On Tailscale's *DNS* page, turn on **HTTPS Certificates**. Then:

```bash
tailscale serve --bg 8090
```

It prints your address, `https://home-mac.<your network>.ts.net`, and comes back by itself after a restart.
Don't use `tailscale funnel`: that one is public.

**6. On the iPhone,** in Safari: open the address, then Share → **Add to Home Screen** (leave *Open as Web
App* on). Open it from its icon and sign in there. Safari and the icon don't share a sign-in.

**7. Try it.** Add an expense with the Mac awake. Then put the Mac to sleep, add another, wake the Mac and
open the app: the second one arrives, once.

## Day to day

- **The same address works on the Mac.** The two Terminal commands are only for development now.
- **"2 waiting"** means that two expenses are only on this phone. They're sent when you open the app and the
  Mac is awake. Open it every few days: the phone can clear an app it thinks you no longer use.
- **Your figures need the Mac awake.** Plugged in with the lid open, it can stay awake (System Settings →
  Battery → Options). On battery it sleeps.
- **You sign in again every 30 days,** on each device. An expense you're adding at that moment waits, and is
  sent once you've signed in. Until you do, the phone can't start a new one without the Mac.
- **Another VPN on the phone** switches Tailscale off while it's on. Expenses wait until it's back.

## Updating

After merging a change, run the installer again, in the project's folder. It backs up, builds what's on GitHub's `main`, and goes back
to the version before if the new one doesn't answer. (That undoes the program, not a change it made to the
database; for that there's the backup.)

```bash
./deploy/mac/install.sh
```

The phone picks up the new pages by itself, by the second time you open the app.

## If something is wrong

- **A lost phone:** remove it on Tailscale's *Machines* page, and choose another password. That signs every
  device out:

  ```bash
  ./deploy/mac/install.sh password
  ```

- **"Can't reach your Mac" while it's awake:** is Tailscale connected on both? Is Docker running? The app
  starts by itself within a few seconds of the database. Its log is `~/Library/Logs/eip.log`.
- **An expense says "Not added yet":** the reason is next to it. It's tried again each time, or remove it and
  add it differently.
- **A new AI key:** run the installer in a Terminal that has the new `OPENAI_API_KEY`.
- **Turning it all off:** `tailscale serve reset`, then `./deploy/mac/install.sh remove`. Your expenses stay in
  the database.
