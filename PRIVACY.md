# Privacy Policy for Sashimi

**Last updated: December 2026**

## Overview

Sashimi is an app for [Jellyfin](https://jellyfin.org) media servers, for Android phones and tablets and for Android TV. This policy explains exactly what Sashimi does with your data.

## Data Collection

**Sashimi does not send any data to the developer.** There is no analytics, no telemetry, no crash reporting, and no advertising in this app. It connects to your Jellyfin server and, only if you use the features listed under [Data transmission](#data-transmission), to a few other services.

### What Sashimi stores on your device

This is kept in the app's private storage, which other apps cannot read:

- **Your server list**: each server's address, name, and your Jellyfin user name and user ID.
- **Your access token** for each server, kept in encrypted preferences whose key lives in the Android Keystore. Sashimi does **not** store your password; it is sent once, at sign-in, to the server you sign in to.
- **Your Requests sign-in**, if you use Requests: the request server's address, your name there, and a sign-in cookie, which is kept in the same encrypted preferences as the access tokens.
- **Your settings**, such as playback and home screen preferences. Playback, display, and Home row settings are also saved in your account on your Jellyfin server, so your other Sashimi apps there use them too. You can turn that off in Settings.
- **Recent searches**, so you can repeat them.
- **What the app remembers for you**: the audio and subtitles you picked for a title, shows you removed from Continue Watching, and reminders you set for a channel's program.
- **Random IDs** that let your Jellyfin server tell your devices apart, and one for Plex, if you use it.
- **Cached files**: pictures the app has shown, subtitles taken out of a video, and the last Wrapped picture you shared.
- **Downloads**: videos, subtitles, and artwork you choose to download, and the playback progress recorded while you watch them offline. These are saved in the app's own storage, never in shared storage.

Signing out removes that server, its token, and your name and sign-in cookie for Requests from the device. If you saved the same server under a second address, that entry and your Requests sign-in stay until you sign out of it too. The rest stays, such as your settings, recent searches, finished downloads, and the address of your request server. Uninstalling the app removes everything above from the device.

If backup is turned on in Android, Android may copy what is listed above to your Google account or to a new device. Access tokens, the Requests sign-in cookie, cached files, downloads, and the IDs for Jellyfin are left out.

### Data transmission

Sashimi talks to **your Jellyfin server**: the address you enter. If you save several, Search asks all of them. Browsing, streaming, downloads, and playback progress go directly between your device and that server, and nowhere else.

Some features also connect to other services, and only if you use or have set up those features:

- **Requests**: to the request server (Seerr or Overseerr) you connect. While you are signed in there, it receives your sign-in, your requests, what you type in Search, which shows you open (to see whether seasons are missing), and which titles on your Watchlist aren't on your Jellyfin server.
- **Signing in with Plex**, for Requests or to connect the Watchlist to Plex: to plex.tv, to get a sign-in code. You enter your Plex password on Plex's own page, never in Sashimi. Plex then gives the app a token for your Plex account. For Requests, the app passes it to your request server. For the Watchlist, it passes it to the Sashimi Lists plugin on your Jellyfin server, which keeps it to sync your Watchlist. After you sign in to Requests with Plex, the app may offer to connect the Watchlist too, and passes the token on only if you say yes. The app itself does not store the token.
- **Pictures in Requests, the Watchlist, and Lists**: posters and other artwork can come straight from The Movie Database (image.tmdb.org) or Plex.
- **Choosing a picture in Edit Artwork**, for server admins: the pictures on offer load straight from the providers your Jellyfin server uses, such as The Movie Database.
- **Playing on a TV with Chromecast**, on phones and tablets: while the player is open, the app looks for Cast devices on your network through Google Play services, which is part of Android. When you pick one, your device passes the video on: the TV gets it from your phone or tablet and is never given your server's address or your sign-in. The TV and Google's player on it are told the title, how long it is and where it is, and other devices on your network can ask the TV for that. While something plays there, your device answers that one TV on your network, and stops when casting ends. Google's Cast library can send Google statistics about its use; Sashimi leaves that part out, but Google Play services and the TV have [Google's own privacy policy](https://policies.google.com/privacy).
- **Trailers in Requests**: open on YouTube, in the YouTube app or your browser.

Like any website, these services see your IP address and what was asked for, such as which picture was loaded.

If you connect over `http://` rather than `https://`, that traffic, including your password at sign-in, is unencrypted on your network. Use HTTPS if your server is reachable from outside your home.

### Permissions

- **Internet and network state**: to reach your server and the services above, and to know when you are offline.
- **Notifications and foreground service (data sync)**: to show download progress while a download you started runs in the background. Notifications also show reminders you set.
- **Foreground service (media playback)**: to keep passing the video on to your TV, with its controls in a notification, while the app is in the background.
- **Run at startup**: to set those reminders again after the device restarts.
- **Keep the device awake**: so that background work, such as a download, can finish, and so that a video on your TV goes on when the screen is off.

### Third-party content

Artwork, ratings, and descriptions for your own library come from your Jellyfin server. Sashimi contacts other services only for the features listed under [Data transmission](#data-transmission). Those services have their own privacy policies.

## Your Jellyfin server

Your Jellyfin server has its own privacy practices, which Sashimi does not control. Refer to the Jellyfin documentation and your server administrator for how data is handled server-side.

## Children's privacy

Sashimi does not knowingly collect information from anyone, including children. Using the app requires a Jellyfin server, which is typically set up by an adult.

## Changes to this policy

This policy may be updated from time to time. Changes will be posted to this page.

## Contact

Questions or concerns: please open an issue on GitHub.

https://github.com/bitstorm-labs/sashimi-android/issues

## Open Source

Sashimi is open source. You can read exactly what it does:

https://github.com/bitstorm-labs/sashimi-android
