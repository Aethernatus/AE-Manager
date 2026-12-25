# AE Manager

**AE Manager** adalah aplikasi Android (Kotlin + Jetpack Compose) bertema netral Terang/Gelap yang menggabungkan **dual-pane file manager** bergaya MT Manager dengan kemudahan sekali ketuk ala ZArchiver, **arsip ZIP & Split APK merger**, **Diff/Hash/Formatter**, **editor APK & file mandiri**, serta **penandatangan APK V1–V4** langsung dari perangkat tanpa perlu PC.

---

## Fitur Utama

### Penandatanganan & Keystore
- **Penandatanganan APK Lengkap:** Mendukung skema **V1 (JAR)**, **V2**, **V3**, serta **V4 (`.idsig`)** menggunakan mesin Kotlin murni (`apksig` + `BouncyCastle`).
- **Quick Build & Sign Tanpa Config:** Satu tombol untuk membangun ulang dan menandatangani APK memakai *Quick Debug Key* bawaan (kata sandi acak dilindungi **Android Keystore AES-256-GCM**) serta menyimpan otomatis preset skema dan alignment terakhir.
- **Pembuat & Pengelola Keystore:** Buat, impor, dan pilih keystore berformat **`JKS`** maupun **`PKCS12`** (RSA 2048/4096 & ECDSA P-256).
- **Verifikasi Signature:** Periksa status APK (terverifikasi, belum bertanda tangan, atau rusak/dimodifikasi), badge tiap skema V1–V4, detail sertifikat, serta salin cepat sidik jari MD5/SHA-1/SHA-256.
- **Brankas Lokal & Cadangan Terenkripsi:** Metadata disimpan lokal (Room) dengan fitur ekspor/impor file cadangan **`.kfbak`** terenkripsi **AES-256-GCM + PBKDF2WithHmacSHA256**.

### Editor APK & File Mandiri
Semua editor dapat digunakan baik **di dalam workspace APK** maupun untuk membuka **file secara mandiri** tanpa APK:
- **APK Explorer & Anti-Zip-Slip:** Jelajahi, cari, filter, tambah/ganti, dan hapus entri APK dengan proteksi *path traversal*.
- **AXML & `resources.arsc` Editor:** Ubah `AndroidManifest.xml`/XML biner menjadi teks XML lalu kemas kembali (`ARSCLib`), plus edit tabel string, **Ganti Massal**, dan **Ekspor/Impor JSON** untuk lokalisasi.
- **DEX & Smali Studio:** Kelola string pool `classes*.dex`, disassemble/reassemble kelas **Smali** (`dexlib2`/`baksmali`/`smali`).
- **Smart Binary & Pro Hex Editor (Solusi `.bin` & `.so`):**
  - Deteksi otomatis format file dari *magic bytes* (GZIP, Zlib, Base64, SQLite, gambar, AXML, ARSC, DEX, ELF `.so`) agar data tidak lagi tampil sebagai karakter acak.
  - Mode **Decode** untuk membuka dan mengodekan ulang data GZIP/Zlib/Base64.
  - Tab **Strings** hingga 2.000 string (ASCII/UTF-16LE) dengan filter panjang minimum (`≥3`, `≥4`, `≥6`) dan *in-place patching* (*null-padding* otomatis).
  - **Pro Hex Editor:** Undo/Redo, **Go To Offset** (hex/desimal), pencarian **Hex / UTF-8 / UTF-16LE** dengan **Find Next** & sorotan hasil, **Replace All Hex**, edit multi-byte (timpa/sisip), **Fill/Sisip & Hapus**, serta **Data Inspector** yang dapat langsung diedit (`Int8`–`Int64`, `UInt8`–`UInt32`, `Float32`, `Double64`, Little/Big Endian).
- **Editor Kode Stabil:** `TextFieldValue` dengan syntax highlighting 1:1, kursor presisi, auto-indent saat menekan Enter (setelah `:`, `{`, `(`, `[`, `<tag>`), Undo/Redo, Cari/Ganti, serta bilah aksesori simbol cepat.

### Alat Produktivitas APK
- **Cari Global di Isi APK:** Pindai teks sekaligus di AXML, `resources.arsc`, string pool `classes*.dex`, dan file kode.
- **Clone / Coexistence APK:** Ubah `packageName`, `app_name`, `versionName`, dan `versionCode` langsung tanpa mengedit AXML manual.
- **Optimasi & Pembersih ABI:** Lihat ukuran tiap arsitektur native (`arm64-v8a`, `armeabi-v7a`, dll.), hapus ABI yang tidak dibutuhkan dan sisa signature lama di `META-INF`, lengkap dengan perkiraan penghematan ukuran.
- **Bandingkan APK (Diff):** Bandingkan isi APK workspace dengan APK lain (ditambah, diubah, dihapus, dan selisih ukuran).
- **Page Alignment Otomatis:** Menyelaraskan library native `.so` pada batas **4KB / 16KB** saat rebuild dan penandatanganan ulang.

> **Catatan tentang file `.so` (C/C++/Rust):** Kompilasi ulang kode sumber C/C++/Rust menjadi `.so` tidak dilakukan langsung di perangkat Android karena keterbatasan toolchain NDK/LLVM dan aturan keamanan sistem. AE Manager mendukung inspeksi metadata ELF `.so` (ABI, 32/64-bit, `DT_NEEDED`), patch string/hex aman *in-place*, penggantian file `.so` hasil compile eksternal (PC/Termux/CI), serta *page alignment* 4KB/16KB otomatis.

---

## Izin, Installer & Mode Akses
- **Akses Semua File:** Mendukung `MANAGE_EXTERNAL_STORAGE` (Android 11+) serta izin penyimpanan klasik (Android 7–10) untuk menjelajahi penyimpanan perangkat secara langsung, plus mode SAF opsional.
- **Installer APK & Split Bundle:** Menginstal **`.apk`**, **`.apks`**, **`.xapk`**, **`.apkm`**, dan arsip split melalui `PackageInstaller.Session` (`REQUEST_INSTALL_PACKAGES`).
- **Mode Shizuku (Non-Root):** Menggunakan **Shizuku API (`13.1.5`)** dan `UserService` AIDL untuk mengakses `/Android/data` & `/Android/obb` pada Android 11–16 tanpa root.
- **Mode Root (`su`):** Shell root dengan escaping POSIX aman untuk menjelajahi `/`, `/data`, `/system`, operasi file, serta ubah izin (`chmod`).
- **Penyimpanan lokal & enkripsi:** Keystore tetap tersimpan di penyimpanan internal aplikasi (`allowBackup="false"`); kata sandi *Quick Debug Key* dilindungi Android Keystore; cadangan `.kfbak` & file `.kfenc` terenkripsi AES-256-GCM.

---

## Build Otomatis & Rilis di GitHub Actions

Repositori ini sudah dilengkapi workflow otomatis di `.github/workflows/build-apk.yml` serta **penomoran versi otomatis** via `version.properties`:

1. Setiap kali ada **`push`** ke branch `main`/`master` atau Anda menekan **Actions → Build & Release AE Manager APK → Run workflow**:
   - Menjalankan unit test & audit otomatis (dapat dimatikan melalui opsi input).
   - Otomatis menaikkan nomor `versionCode` dan `versionPatch` menggunakan nomor run CI (`github.run_number`) tanpa meng-*commit* balik `version.properties`, sehingga tidak menimbulkan konflik saat push.
   - Membuat **changelog otomatis** dari riwayat commit beserta nilai **SHA-256** APK.
   - Membangun APK (`AE-Manager-v...apk`) dan langsung menerbitkannya sebagai **Latest Release** di halaman **GitHub Releases** (sekaligus mengunggahnya sebagai **Artifact**).
2. **Mode Build:**
   - **`debug` (default):** Langsung berjalan tanpa perlu mengatur secret apa pun.
   - **`release` (opsional):** Tambahkan GitHub Secrets berikut di *Settings → Secrets and variables → Actions*:
     - `KEYSTORE_BASE64` — isi file `.jks` (alias `upload`) dalam format Base64.
     - `STORE_PASSWORD` — kata sandi keystore.
     - `KEY_PASSWORD` — kata sandi alias kunci.

Pastikan izin workflow sudah aktif di *Settings → Actions → General → Workflow permissions → Read and write permissions* agar penerbitan GitHub Release berjalan lancar.

---

## Teknologi
- **Bahasa & UI:** Kotlin, Jetpack Compose, Material Design 3 (tema gelap adaptif)
- **Signing & Kriptografi:** Google `apksig`, BouncyCastle (`bcprov` / `bcpkix`), pure Kotlin JKS engine, Android Keystore
- **APK & Bytecode:** `ARSCLib`, `smali-dexlib2`, `baksmali`, `smali`
- **Penyimpanan:** Room Database, Storage Access Framework (SAF)
- **Build System:** Gradle (Kotlin DSL), auto-versioning `version.properties`, GitHub Actions
