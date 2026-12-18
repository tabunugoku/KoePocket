# KoePocket

[![Latest release](https://img.shields.io/github/v/release/tabunugoku/KoePocket)](https://github.com/tabunugoku/KoePocket/releases/latest)
[![CI on main](https://img.shields.io/github/actions/workflow/status/tabunugoku/KoePocket/test.yml?branch=main&label=CI)](https://github.com/tabunugoku/KoePocket/actions/workflows/test.yml?query=branch%3Amain)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84)](#installation-and-updates)
[![License](https://img.shields.io/github/license/tabunugoku/KoePocket)](LICENSE)

An unofficial, personal-use Android viewer for the voice board [Koe-Koe](https://koe-koe.com).
Browse, search and play posts, manage favorites and folders, and save audio. It is not affiliated with Koe-Koe's operators or its posters.

**For users aged 18 and over only (high school students and younger may not use this app).** A confirmation screen is shown on first launch.

Project page: https://tabunugoku.github.io/KoePocket/

<p>
  <img src="docs/img/agreement.png" width="13%" alt="First-launch confirmation">
  <img src="docs/img/home.png" width="13%" alt="Home">
  <img src="docs/img/detail.png" width="13%" alt="Post details and playback">
  <img src="docs/img/search.png" width="13%" alt="Search">
  <img src="docs/img/favorites.png" width="13%" alt="Favorites">
  <img src="docs/img/downloads.png" width="13%" alt="Saved">
  <img src="docs/img/settings.png" width="13%" alt="Settings">
</p>

The posts shown in the screenshots are dummies made for testing. They are not real posts.

## Features

### Browsing and search

- Browse the post list by category (All, Female, Male, Couples), and narrow it by genre or tag. A tag picker sheet with search is available.
- Search by keyword, optionally limited to one or more genders. Search history is kept, and entries can be removed one at a time or all at once.
- Tap a poster's name on a post to list that poster's posts.
- Pull down to refresh. Tapping the selected tab again scrolls it to the top.

### Playback

- Playback continues in the background, using Media3 (ExoPlayer) and a media session. Playback can be controlled from the notification, the lock screen and earphone buttons.
- A mini player stays at the bottom of the screen while you browse.
- Saved audio plays offline. If a saved file can no longer be opened, playback switches to streaming from the site when a stream URL is available. This switch is not made while you are viewing a saved post offline.

### Favorites, folders and saving

- Create, rename, delete and select folders for favorites and saved audio. Folders are logical groupings inside the app only, so audio files are not split into subfolders. The folder picker has a search box. Deleting a folder does not delete its items; they return to unsorted.
- Select multiple items to move or remove them at once.
- Automatically save audio when it is added to favorites. This is on by default and can be turned off in Settings.
- Keep favorites and saved audio in matching folders. This is on by default. Moving an item in one list also moves it in the other. It can be turned off in Settings.
- Posts that have been removed from the site are marked with a badge. Their saved audio can still be played.

### Privacy and display

- Material Design 3 light and dark themes, following the device setting.
- Five interface languages, which can be set independently of the device language (see [Languages](#languages)).
- The screen is hidden from the recent-apps list and blocked from screenshots and screen recording. This is on by default.
- Playback and download notifications can be disguised with a different app name and title. This is off by default (see [Privacy and Security](#privacy-and-security)).

## Installation and Updates

### Installation

1. Download `KoePocket-x.y.z.apk` from [Releases](../../releases).
2. Allow installing apps from unknown sources on your device, then open the APK.
3. If Play Protect shows a prompt, you can choose "Don't send" if you wish.
4. Optionally, compare the SHA-256 hash of the APK with the value on the release page, if one is listed. On Windows, use `certutil -hashfile KoePocket-x.y.z.apk SHA256`. On Linux, use `sha256sum KoePocket-x.y.z.apk`. On macOS, use `shasum -a 256 KoePocket-x.y.z.apk`.

Requires Android 8.0 (API 26) or later. Not published on Google Play.

### Updating

Releases are signed with the same key, so a newer APK can be installed over an existing version. Your favorites, folders, settings and saved audio are kept. Android does not allow installing an older version over a newer one.

## Languages

Supports Japanese, English, Simplified Chinese, Traditional Chinese and Korean. You can switch the language in Settings, independently of the device language. Post titles, bodies, comments and tags are shown in the site's original Japanese.

## Privacy and Security

- Favorites, folders, search history, settings and the browsing cache are stored on the device and are not sent to the author or to Koe-Koe. Saved audio is also stored on the device by default, unless you select another location (such as a cloud-backed folder) in the system folder picker. Search keywords you enter are sent to Koe-Koe to fetch results.
- There are no accounts, analytics, ads or crash reporting.
- Page requests are sent to `https://koe-koe.com` over HTTPS. Cleartext (plain HTTP) traffic is disabled (`usesCleartextTraffic="false"`). Cloud backup is disabled (`allowBackup="false"`).
- Audio requests for playback and downloads are limited to HTTPS URLs on koe-koe.com or its subdomains. Each redirect target is checked against the same rule before the app connects to it. Audio is not written to the HTTP cache.
- The HTTP browsing cache holds temporary page data (lists, posts and tag indexes), up to 20 MiB. You can clear it in Settings.
- On Android 10 and later, saved audio goes to `Music/KoePocket` by default. It is written through MediaStore, so no storage permission is required. If MediaStore cannot be used, audio is saved to an app-specific folder instead. On Android 9 and earlier, audio is saved to an app-specific folder.
- You can choose another folder in Settings with the system folder picker. Only folders that the picker grants persistent access to can be selected. The new folder applies to downloads made after the change; existing files are not moved.
- Because the default folder is in the device's music folder, other music and file-manager apps may show the saved audio.
- Uninstalling the app removes its data (favorites, folders, settings) and its app-specific folder. Audio in `Music/KoePocket`, and audio in a folder you chose with the picker, is not removed. Delete those files manually if you no longer need them.
- Hiding the screen is on by default. The app sets `FLAG_SECURE`, which hides the screen from the recent-apps list and blocks screenshots and screen recording. How the system applies this depends on the OS and device. It can be changed in Settings.
- Notification disguise is off by default. When it is on, the title shown on playback and download notifications is replaced with the text you set. The app name on those notifications is replaced only where the system grants the app the `SUBSTITUTE_NOTIFICATION_APP_NAME` permission. Most devices do not grant this to ordinary apps, so the app name may not change depending on the device.
- To report a vulnerability, see [SECURITY.md](SECURITY.md).

## Disclaimer

- Rights to the audio and text belong to the posters, Koe-Koe, or their respective rights holders. Follow Koe-Koe's [Terms of Use](https://koe-koe.com/kiyaku.php), keep saved audio for private use only, and do not copy, repost, transmit publicly, or redistribute it without permission.
- This app is free and non-commercial, with no ads. Because Article 2 of Koe-Koe's Terms of Use prohibits commercial activity without the site's permission, it will never be paid or ad-supported.
- Follow Koe-Koe's Terms of Use. The app may stop working without notice if the terms or the site's structure change.
- If Koe-Koe's operators make contact, the repository and pages will be taken down.
- Provided as is. The author accepts no liability for any damage arising from its use.

## Build and Test

Requirements:

- JDK 17
- Android SDK (`compileSdk 37`, `minSdk 26`, `targetSdk 35`)
- The Gradle Wrapper is included in the repository.

Debug build:

```
gradlew.bat assembleDebug
```

Unit tests, lint and release build check:

```
gradlew.bat testDebugUnitTest lintDebug assembleRelease
```

On Windows, use `gradlew.bat ...` in Command Prompt, or `.\gradlew.bat ...` in PowerShell. On Linux or macOS, use `./gradlew ...`.

For release signing, place a `keystore.properties` (`storeFile` / `storePassword` / `keyAlias` / `keyPassword`) in the project root,
and `assembleRelease` will apply it. Without this file, the release build is not signed. This file and the keystore are not included in the repository.

## License

This project is released under the [MIT License](LICENSE).

<details>
<summary>日本語 (Japanese)</summary>

# KoePocket

[![最新リリース](https://img.shields.io/github/v/release/tabunugoku/KoePocket)](https://github.com/tabunugoku/KoePocket/releases/latest)
[![main ブランチの CI](https://img.shields.io/github/actions/workflow/status/tabunugoku/KoePocket/test.yml?branch=main&label=CI)](https://github.com/tabunugoku/KoePocket/actions/workflows/test.yml?query=branch%3Amain)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84)](#インストールと更新)
[![ライセンス](https://img.shields.io/github/license/tabunugoku/KoePocket)](LICENSE)

音声掲示板 [Koe-Koe](https://koe-koe.com) を Android で閲覧するための、個人利用向けの非公式ビューアです。
一覧・検索・再生、お気に入りとフォルダ管理、音声の保存ができます。Koe-Koe の運営者・投稿者とは無関係です。

**18歳以上の方のみ利用できます（高校生以下の方は利用できません）。** 初回起動時に確認画面を出します。

紹介ページ: https://tabunugoku.github.io/KoePocket/

<p>
  <img src="docs/img/agreement.png" width="13%" alt="初回起動時の確認">
  <img src="docs/img/home.png" width="13%" alt="ホーム">
  <img src="docs/img/detail.png" width="13%" alt="投稿の詳細と再生">
  <img src="docs/img/search.png" width="13%" alt="検索">
  <img src="docs/img/favorites.png" width="13%" alt="お気に入り">
  <img src="docs/img/downloads.png" width="13%" alt="保存済み">
  <img src="docs/img/settings.png" width="13%" alt="設定">
</p>

画像に写る投稿は、動作確認用に作ったダミーです。実在の投稿ではありません。

## 主な機能

### 閲覧と検索

- 一覧を性別カテゴリ (全て / 女性 / 男性 / カップル) で表示し、ジャンルやタグで絞り込めます。タグは検索できるシートから選べます。
- キーワードで検索できます。性別は複数選択で絞り込めます。検索履歴は保存され、1件ずつ、またはすべて削除できます。
- 投稿の詳細で投稿者名をタップすると、その投稿者の投稿一覧を開きます。
- 引き下げると一覧を更新します。選択中のタブをもう一度押すと、先頭へ戻ります。

### 再生

- Media3 (ExoPlayer) とメディアセッションを使い、バックグラウンドで再生を続けます。通知、ロック画面、イヤホンのボタンから操作できます。
- 閲覧中も、画面下にミニプレイヤーを表示します。
- 保存済みの音声はオフラインで再生できます。保存したファイルを開けないときは、配信 URL を取得できている場合に、サイトからの再生へ切り替えます。オフラインで保存済みの投稿を表示しているときは切り替えません。

### お気に入り・フォルダ・保存

- お気に入りと保存済みの音声を、フォルダで分けて管理できます。フォルダは作成・改名・削除ができ、選択画面には検索欄があります。フォルダを削除しても中の項目は消えず、未分類に戻ります。フォルダはアプリ内の論理的な分類で、音声ファイルは実際のフォルダに分けません。
- 複数選択して、まとめて移動や削除ができます。
- お気に入りに追加すると、自動で保存します。既定でオンです。設定でオフにできます。
- お気に入りと保存済みで、フォルダ分けを同期します。既定でオンです。片方で移動すると、もう片方も移動します。設定でオフにできます。
- サイトから削除された投稿には、バッジを表示します。保存済みの音声は引き続き再生できます。

### プライバシーと表示

- Material Design 3 のライト / ダークテーマに対応し、端末の設定に従います。
- 表示言語は 5 種類から選べます。端末の言語とは別に切り替えられます (「[言語](#言語)」を参照)。
- 最近使ったアプリの一覧から画面を隠し、スクリーンショットと画面録画を止めます。既定でオンです。
- 再生通知と保存中の通知のアプリ名・タイトルを、別の文字に置き換えられます。既定でオフです (「[プライバシーとセキュリティ](#プライバシーとセキュリティ)」を参照)。

## インストールと更新

### インストール

1. [Releases](../../releases) から `KoePocket-x.y.z.apk` をダウンロードします。
2. 端末で「提供元不明のアプリ」のインストールを許可してから、APK を開きます。
3. Play プロテクトの確認が出たら、必要に応じて「送信しない」を選べます。
4. 必要に応じて、APK の SHA-256 ハッシュを確認できます。リリースページにハッシュが載っている場合は、それと照合してください。Windows では `certutil -hashfile KoePocket-x.y.z.apk SHA256`、Linux では `sha256sum KoePocket-x.y.z.apk`、macOS では `shasum -a 256 KoePocket-x.y.z.apk` を使います。

Android 8.0 (API 26) 以上が必要です。Google Play では公開していません。

### 更新

リリースは同じ署名キーで署名されるため、新しい APK は既存のバージョンの上から入れられます。お気に入り・フォルダ・設定・保存した音声は残ります。新しいバージョンの上から古いバージョンを入れることはできません (Android の仕様です)。

## 言語

日本語・English・简体中文・繁體中文・한국어に対応しています。設定の「言語」で、端末の設定とは別に切り替えられます。投稿のタイトル・本文・コメント・タグは、サイトの日本語のまま表示します。

## プライバシーとセキュリティ

- お気に入り・フォルダ・検索履歴・設定・閲覧キャッシュは端末内に保存し、作者や Koe-Koe へは送信しません。保存した音声も既定では端末内に保存します（フォルダ選択画面でクラウド連携の保存先を選んだ場合を除きます）。入力した検索キーワードは、検索結果を取得するために Koe-Koe へ送信します。
- アカウント・解析・広告・クラッシュ収集はありません。
- ページの取得は `https://koe-koe.com` への HTTPS 通信で行います。平文の HTTP 通信は無効です (`usesCleartextTraffic="false"`)。クラウドバックアップも無効です (`allowBackup="false"`)。
- 音声の取得 (再生・ダウンロード) は、HTTPS かつ koe-koe.com またはそのサブドメインの URL に限ります。リダイレクト先も、同じ条件で接続する前に確認します。音声は HTTP のキャッシュに残しません。
- 閲覧用の HTTP キャッシュは、一覧・投稿・タグ一覧ページの一時データを最大 20 MiB まで保存します。設定から削除できます。
- Android 10 以上では、保存先は既定で `Music/KoePocket` です。MediaStore を使って書き込むため、ストレージの権限は不要です。MediaStore を使えないときは、アプリ専用のフォルダに保存します。Android 9 以下では、アプリ専用のフォルダに保存します。
- 設定からシステムのフォルダ選択画面で、任意のフォルダに変更できます。選べるのは、永続的なアクセス権を付与できる提供元のフォルダだけです。変更は以後にダウンロードする音声から適用し、すでに保存した音声は移動しません。
- 既定の保存先は端末の音楽フォルダにあるため、他の音楽アプリやファイル管理アプリに保存した音声が表示されることがあります。
- アプリをアンインストールすると、お気に入りや設定などのアプリのデータと、アプリ専用のフォルダは削除されます。`Music/KoePocket` の音声や、フォルダ選択画面で選んだフォルダの音声は残るため、不要なら手動で削除してください。
- 画面を隠す設定は既定でオンです。アプリは `FLAG_SECURE` を設定し、最近使ったアプリの一覧への表示、スクリーンショット、画面録画を止めます。実際の動作は OS と端末によって異なります。設定で変更できます。
- 通知の偽装は既定でオフです。オンにすると、再生通知とダウンロード通知に表示されるタイトルを、設定した文字に置き換えます。通知のアプリ名は、端末がアプリに `SUBSTITUTE_NOTIFICATION_APP_NAME` 権限を与えたときだけ置き換わります。多くの端末では一般のアプリには与えられないため、端末によってはアプリ名が変わりません。
- 脆弱性を見つけた場合は、[SECURITY.md](SECURITY.md) を参照してください。

## 免責

- 音声・文章の権利は投稿者・Koe-Koe または各権利者に帰属します。Koe-Koe の[利用規約](https://koe-koe.com/kiyaku.php)に従い、保存した音声は私的利用にとどめ、無断での複製・転載・公衆送信・再配布はしないでください。
- このアプリは無料・非営利で、広告はありません。Koe-Koe の利用規約第2条が許可のない営利目的の行為を禁じているため、今後も有料化や広告の追加はしません。
- Koe-Koe の利用規約に従ってください。規約やサイトの構造が変わると、予告なく動かなくなることがあります。
- Koe-Koe の運営者から連絡があった場合は、リポジトリとページの公開を停止します。
- 現状のまま提供します。利用による損害について作者は責任を負いません。

## ビルドとテスト

要件:

- JDK 17
- Android SDK (`compileSdk 37`、`minSdk 26`、`targetSdk 35`)
- Gradle Wrapper はリポジトリに同梱しています。

デバッグビルド:

```
gradlew.bat assembleDebug
```

単体テスト・Lint・リリースビルドの確認:

```
gradlew.bat testDebugUnitTest lintDebug assembleRelease
```

Windows のコマンドプロンプトでは `gradlew.bat ...`、PowerShell では `.\gradlew.bat ...` を使います。Linux・macOS では `./gradlew ...` を使います。

リリース署名は、ルートに `keystore.properties` (`storeFile` / `storePassword` / `keyAlias` / `keyPassword`) を置くと
`assembleRelease` で適用されます。このファイルがない場合、リリースビルドは署名されません。このファイルとキーストアはリポジトリに含めません。

## ライセンス

このプロジェクトは [MIT ライセンス](LICENSE) で公開しています。

</details>
