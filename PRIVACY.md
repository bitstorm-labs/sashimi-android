# Privacy Policy for Sashimi

**Last updated: December 2026**

## Overview

Sashimi is an app for [Jellyfin](https://jellyfin.org) media servers, for Android phones and tablets and for Android TV. This policy explains exactly what Sashimi does with your data.

## Data Collection

**Sashimi does not send any data to the developer.** There is no analytics, no telemetry, no crash reporting, and no advertising in this app. It connects to your Jellyfin server and, only if you use the features listed under [Data transmission](#data-transmission), to a few other services.

### What Sashimi stores on your device

All of this stays in the app's private storage, which other apps cannot read:

- **Your server list**: each server's address, name, and your Jellyfin user name and user ID.
- **Your access token** for each server, kept in encrypted preferences whose key lives in the Android Keystore. Sashimi does **not** store your password; it is sent once, at sign-in, to the server you sign in to.
- **Your Requests sign-in**, if you use Requests: the request server's address, your name there, and a sign-in cookie, which is kept in the same encrypted preferences as the access tokens.
- **Your settings**, such as playback and home screen preferences.
- **Recent searches**, so you can repeat them.
- **Downloads**: videos, subtitles, and artwork you choose to download, and the playback progress recorded while you watch them offline. These are saved in the app's own storage, never in shared storage.

Signing out removes that server's token and your Requests sign-in from the device. Uninstalling the app removes everything above.

If backup is turned on in Android, Android may copy your settings, server list, request server address, and recent searches to your Google account or to a new device. Access tokens, the Requests sign-in cookie, and downloads are left out.

### Data transmission

Sashimi talks to **your Jellyfin server**: the address you enter. Browsing, streaming, downloads, and playback progress go directly between your device and that server, and nowhere else.

Some features also connect to other services, and only when you use them:

- **Requests**: to the request server (Seerr or Overseerr) you connect. It receives your sign-in there, your searches, and your requests.
- **Signing in to Requests with Plex**: to plex.tv, to get a sign-in code. You enter your Plex password on Plex's own page, never in Sashimi.
- **Pictures in Requests, the Watchlist, and Lists**: posters and other artwork can come straight from The Movie Database (image.tmdb.org) or Plex. Like any website, those services see your IP address and which picture was loaded.
- **Trailers in Requests**: open on YouTube, in the YouTube app or your browser.

If you connect over `http://` rather than `https://`, that traffic, including your password at sign-in, is unencrypted on your network. Use HTTPS if your server is reachable from outside your home.

### Permissions

- **Internet and network state**: to reach your server and the services above, and to know when you are offline.
- **Notifications and foreground service (data sync)**: to show download progress while a download you started runs in the background.

### Third-party content

Artwork, ratings, and descriptions for your own library come from your Jellyfin server. Apart from the features listed under [Data transmission](#data-transmission), Sashimi makes **no network requests to any third party.** Those services have their own privacy policies.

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
