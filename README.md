# simplefy

Pemutar musik Android bergaya Spotify dengan antarmuka kaca. Musik diambil dari YouTube Music lewat NewPipeExtractor.

## Fitur

- **Beranda**: pintasan, baru diputar, rekomendasi "karena kamu suka" dari lagu yang paling sering diputar, tangga lagu negaramu (Apple Music, cadangan Deezer), artis dan genre populer.
- **Cari**: saran otomatis, lagu atau video musik, riwayat pencarian.
- **Impor akurat**: Spotify, Deezer, YouTube Music, CSV/TXT. Pencocokan memakai judul, artis, durasi, dan versi (live/remix/akustik); hasil ragu bisa dicek manual.
- **Pemutar**: warna dinamis dari sampul, lirik tersinkron (LRCLIB), antrean, acak/ulang, timer tidur, bagikan.
- **Offline**: unduh lagu, putar musik di perangkat, putar di latar belakang dan layar kunci.

## Build

Push ke `main`; GitHub Actions membangun APK (Actions → Artifacts, atau Releases).

### Penandatanganan

Kunci penandatanganan dibuat otomatis pada build pertama dan disimpan di cache Actions, sehingga build berikutnya bisa memperbarui aplikasi tanpa uninstall. Cache dihapus GitHub bila tidak dipakai 7 hari; jika itu terjadi, uninstall sekali lalu pasang ulang.

Untuk kunci permanen, buat sekali lalu simpan sebagai secret `KEYSTORE_B64`:

```
keytool -genkeypair -keystore melodia-release.jks -alias melodia -keyalg RSA -keysize 2048 -validity 10000 -storepass melodia123 -keypass melodia123 -dname "CN=simplefy"
base64 -w0 melodia-release.jks
```

Settings → Secrets and variables → Actions → New repository secret.

## Catatan

- Min SDK 26, Kotlin + Jetpack Compose, Media3 (ExoPlayer + MediaSession), WorkManager untuk unduhan.
- Library NewPipeExtractor berlisensi GPLv3.
