# Rout Watch

Kumpulan ekstensi [Cloudstream](https://github.com/recloudstream/cloudstream) berisi sumber
streaming subtitle Indonesia.

## Menambahkan ke Cloudstream

Buka **Pengaturan → Ekstensi → Tambah repository**, lalu tempel URL berikut:

```
https://ifanid.github.io/rout-watch-ext/repo.json
```

## Modul

Modul yang tersedia saat ini:

- `Idlix` (`idlixmovie.com`, API `z3.idlixku.com`) — film dan series dengan pencarian, detail
  episode per season, subtitle Indonesia, dan rekomendasi. Tanpa login resolusi dibatasi 720p;
  masuk akun menaikkannya sampai 1080p.
- Beranda: **Film Terbaru**, **Series Terbaru**, serta jaringan **Netflix**, **Disney+**, **HBO**,
  **Amazon Prime**, dan **Apple TV+**.
- Pengaturan (tombol gear): login akun Idlix (email/username + kata sandi) untuk membuka
  resolusi sampai 1080p.
- `Anichin` (`anichin.moe`) — donghua dengan pencarian, daftar series, detail episode, dan mirror
  server. Video diserahkan ke extractor bawaan Cloudstream (ok.ru, Dailymotion, dan sejenisnya).
- Beranda: **Rilisan Terbaru** dan **Rekomendasi** (satu baris per genre).
- `Oppadrama` (`oppa.biz`) — drama Korea, film, dan variety show dengan pencarian, daftar episode
  per judul, tautan unduhan, serta pemutaran lewat API player `vid.oppadrama.cc`.
- Beranda: **Episode Terbaru**, **Sedang Tayang**, **Drama** (dan per negara),
  **Series Barat**, **Netflix**, **Film** (dan per negara), **Variety Show**, serta **Animasi**.
- `Kazefuri` (`sv4.kazefuri.cloud`) — donghua dengan pencarian, daftar series, dan mirror
  Premium, Dailymotion, OK.ru, serta Rumble.
- Beranda: **Series Terbaru**, **Terpopuler Hari Ini**, dan **Populer** — rentang Mingguan,
  Bulanan, atau Sepanjang Waktu dipilih lewat tombol gear.

## Prasyarat build

- **JDK 21** — proyek ini memakai AGP 8.7.3 dan belum kompatibel dengan JDK 25.
- **Android SDK** platform 35 beserta build-tools. Arahkan lewat variabel `ANDROID_HOME`,
  `ANDROID_SDK_ROOT`, atau `sdk.dir` di `local.properties`.

Pastikan `JAVA_HOME` sudah menunjuk ke JDK 21 sebelum menjalankan Gradle.

## Build lokal

Linux / macOS:

```bash
JAVA_HOME=/path/ke/jdk-21 ./gradlew makePluginsJson
```

Windows (Command Prompt):

```bat
set JAVA_HOME=C:\path\ke\jdk-21
gradlew.bat makePluginsJson
```

Windows (PowerShell):

```powershell
$env:JAVA_HOME = "C:\path\ke\jdk-21"
.\gradlew.bat makePluginsJson
```

Kalau `JAVA_HOME` sudah menunjuk JDK 21, cukup `./gradlew makePluginsJson` (Linux/macOS)
atau `gradlew.bat makePluginsJson` (Windows).

Hasilnya: `build/plugins.json` dan `<modul>/build/<Modul>.cs3`.

## Uji tanpa publish

Skrip ini butuh bash dan `python3` (Linux, macOS, atau WSL):

```bash
./tools/local-repo.sh
```

Setelah server jalan, tempel URL berikut di Cloudstream (**Pengaturan → Ekstensi → Tambah
repository**):

```
http://127.0.0.1:8787/repo.json
```

## Publish (khusus maintainer)

Repo manifest yang disajikan ke pengguna ada di
[IfanID/rout-watch-ext](https://github.com/IfanID/rout-watch-ext). Skrip publish butuh bash
(Linux, macOS, atau WSL).

```bash
./tools/publish-repo.sh
git -C ../rout-watch-ext add -A
git -C ../rout-watch-ext commit -m "build: perbarui plugin"
git -C ../rout-watch-ext push
```

## Lisensi

Dirilis ke domain publik, tanpa syarat. Berbasis template
[TestPlugins](https://github.com/recloudstream/TestPlugins).
