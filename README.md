# niboshi-video-player

Android が標準で再生を保証しない形式も扱う、個人用の動画プレイヤーです。

- 普段は Media3 で再生し、再生できない動画と ASS 字幕付きの動画は自動で libVLC に切り替えます。
- 端末内のファイルだけを再生し、通信はしません。通信の権限（`INTERNET` など）が混ざるとビルドが失敗します。
- 対象は Android 12 以降の arm64 端末です（Pixel 9 Pro 用）。

## adb でインストールする

### 1. PC を準備する

- JDK 21
- Android SDK（Android Studio を入れれば揃います）。次の環境変数を設定します。

  ```sh
  export ANDROID_HOME="$HOME/Android/Sdk"          # macOS は "$HOME/Library/Android/sdk"
  export PATH="$PATH:$ANDROID_HOME/platform-tools"  # adb を使えるようにする
  ```

  Windows は `ANDROID_HOME` に `%LOCALAPPDATA%\Android\Sdk` を設定し、`%LOCALAPPDATA%\Android\Sdk\platform-tools` を `PATH` に加えます。

不足している SDK の部品は、ライセンスに同意済みなら初回のビルドで自動的に入ります。ビルドするときは PC のインターネット接続が必要です。

### 2. スマホを準備する

1. 「設定 > デバイス情報」の「ビルド番号」を 7 回タップし、開発者向けオプションを有効にします。
2. 「設定 > システム > 開発者向けオプション」で「USB デバッグ」をオンにします。
3. USB で PC につなぎ、スマホに出る確認で許可します。
4. PC で接続を確かめます。端末名の横に `device` と出れば準備完了です。

   ```sh
   adb devices
   ```

   `unauthorized` と出たら、スマホの確認画面で許可してください。

### 3. ビルドしてインストールする

リポジトリのフォルダで実行します。Windows では `./gradlew` を `.\gradlew.bat` に読み替えてください。

```sh
./gradlew installRelease
```

ビルドから adb でのインストールまでを続けて行います。`BUILD SUCCESSFUL` と出たら、スマホで「動画プレイヤー」を開きます。更新するときも同じ手順です。

### うまくいかないとき

- **`INSTALL_FAILED_UPDATE_INCOMPATIBLE`**：別の PC でビルドした版が入っています。次のコマンドで消してから、もう一度インストールします。登録したフォルダと再生位置も消えます。

  ```sh
  adb uninstall app.localplayer
  ```

- **端末が複数つながっている**：`installRelease` はつながっている端末すべてに入れようとします。1 台だけに入れるときは、`adb devices` で出た番号を環境変数 `ANDROID_SERIAL` に設定してから実行します。
- **`INSTALL_FAILED_NO_MATCHING_ABIS`**：arm64 以外の端末です。x86_64 のエミュレーターなら、ビルド時に `-Pabi=x86_64` を付けます。

試作版の「再生テスト」は別のアプリとして残ります。不要なら `adb uninstall app.localplayer.prototype` で消せます。

## 使い方

1. 「フォルダを追加」で動画の入ったフォルダを登録します。サブフォルダの中も対象で、アプリを開くたびに読み直します。1 本だけなら「ファイルを追加」を使います。
2. 一覧から動画を選ぶと再生します。前回の続きがあれば、そこから始まります。
3. 画面をタップすると、操作ボタンが出たり隠れたりします。スマホの向きを変えると映像も回ります。
4. 「音声」「字幕」でトラックを選びます。その右のボタンで、エンジンを「自動」「Media3」「libVLC」から選べます。選んだエンジンは動画ごとに覚えます。

ファイル管理アプリなどで動画を開くときも、選択肢に「動画プレイヤー」が出ます。この場合は一覧に加えず、戻ると元のアプリに帰ります。再生位置は、一覧から開いたときとは別に覚えます。古い動画は種類不明のファイルとして渡されることがあるため、動画でない種類不明のファイルでも選択肢に出ます。

アプリから離れると一時停止します。バックグラウンド再生はありません。

libVLC で初めて映像を出すときは、端末のフォントを読み込むため時間がかかります。

## 開発

```sh
./gradlew testDebugUnitTest
```
