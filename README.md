# Melodia

Pemutar musik Android bergaya Spotify dengan antarmuka kaca (glass). Musik diambil dari YouTube Music lewat NewPipeExtractor.

## Fitur

- **Beranda**: pintasan (favorit, unduhan, playlist), baru diputar, tangga lagu populer negaramu (Deezer Charts, dicocokkan ke YouTube Music), rekomendasi "mirip yang kamu dengar" dari lagu yang paling sering diputar, dan jelajah kategori.
- **Cari**: saran otomatis, lagu atau video musik, riwayat pencarian.
- **Impor akurat**: Spotify, Deezer, YouTube Music, CSV/TXT. Pencocokan memakai judul, artis, durasi, dan versi (live/remix/akustik); hasil ragu bisa dicek manual.
- **Pemutar**: warna dinamis dari sampul, lirik tersinkron (LRCLIB), antrean, acak/ulang, timer tidur, radio dari lagu, bagikan.
- **Offline**: unduh lagu, putar musik di perangkat, putar di latar belakang dan layar kunci.

## Build

Push ke `main`; GitHub Actions membangun APK (Actions → Artifacts, atau Releases).

### Penandatanganan

Tanpa pengaturan, tiap build memakai kunci baru, sehingga memperbarui aplikasi mengharuskan uninstall dulu (playlist lokal hilang). Agar bisa update langsung, buat kunci sekali lalu simpan sebagai secret `KEYSTORE_B64`:

```
keytool -genkeypair -keystore melodia-release.jks -alias melodia -keyalg RSA -keysize 2048 -validity 10000 -storepass melodia123 -keypass melodia123 -dname "CN=Melodia"
base64 -w0 melodia-release.jks
```

Settings → Secrets and variables → Actions → New repository secret.

## Catatan

- Min SDK 26, Kotlin + Jetpack Compose, Media3 (ExoPlayer + MediaSession), WorkManager untuk unduhan.
- Library NewPipeExtractor berlisensi GPLv3.
