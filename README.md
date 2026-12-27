# Peta J5 (prototipe)

Menampilkan Google Maps dari HP Android di layar J5, dan bisa disentuh. Belum ada split screen atau YouTube.
Suara navigasi tidak dikirim aplikasi ini; suara keluar dari HP, atau dari mobil bila HP
tersambung lewat Bluetooth **dan** sumber Media di J5 adalah Bluetooth. Pilih Bluetooth di Media J5 dulu; dengan begitu musik
dan suara Gemini terdengar dari speaker mobil.

> **Status (27 Desember 2026):** sudah jalan dengan Galaxy S26 Ultra (Android 17) lewat Wi-Fi rumah dan hotspot, mobil parkir.
> Peta, geser, papan ketik, dan sambung ulang diuji di J5; cubit dan tombol Kembali diuji di HP lewat USB.
> Peta tetap jalan saat HP terkunci juga sudah diuji. Lewat hotspot 2,4 GHz: 50-60 gambar/detik, 4 Mbit/s,
> jeda jaringan 50-110 ms. Pencarian lewat suara Gemini tampil di J5 dan jawabannya terdengar. Belum diuji: hotspot 5 GHz, navigasi saat mobil berjalan, pemakaian lama, dan HP merek lain.

## Cara kerjanya

- Aplikasi hanya dipasang di J5. Di HP tidak ada aplikasi yang dipasang.
- J5 menyambung ke HP lewat ADB, menyalin dirinya ke `/data/local/tmp/peta-j5.apk`, lalu menjalankannya sementara.
- Maps dibuka di layar virtual, jadi layar utama HP tetap bisa dipakai.
- Aplikasi lain yang terbuka di layar J5 langsung diganti kembali oleh Maps. Ini mencegah video tampil saat mobil berjalan.

- Selama Peta J5 terbuka, Android Auto di HP dihentikan. Kalau tidak, Maps hanya menampilkan daftar arah tanpa peta.
  Setelah Peta J5 ditutup, Android Auto boleh tersambung lagi; mungkin kabelnya perlu dicolok ulang.
- J5 memutus Bluetooth media selama Android Auto aktif. Peta J5 menyambungkannya lagi ke mobil yang terakhir tersambung,
  kecuali HP sedang memakai headset lain.
- Tautan peta yang dibuka di HP, misalnya hasil pencarian Gemini, diteruskan ke Maps di J5. Untuk itu, selama Peta J5
  tampil, Android memberi tahu aplikasi ini setiap kali ada aplikasi dibuka di HP. Selain tautan Maps, semuanya langsung
  diizinkan dan tidak dicatat.

## Yang dibutuhkan

- HP Android 11 atau lebih baru, dengan Google Maps. Android 13 ke atas disarankan supaya tetap jalan saat HP terkunci.
- Laptop, hanya untuk memasang aplikasi di J5.
- Kabel USB data. Setiap kali HP selesai di-restart, HP dicolokkan sebentar ke port USB mobil.
- Mobil **parkir, posisi P, rem parkir aktif** selama pemasangan dan pengujian.

## 1. Siapkan HP

1. Buka Setelan > Tentang ponsel, lalu ketuk "Nomor build" tujuh kali.
2. Buka Opsi developer, lalu aktifkan "USB debugging". Di Xiaomi/Redmi/POCO aktifkan juga "USB debugging (Security settings)", karena tanpa itu sentuhan ditolak.
   Di Samsung, matikan dulu "Pemblokir Otomatis" (Auto Blocker) bila menunya abu-abu.

## 2. Pasang di J5

```bash
./pasang.sh IP_MOBIL:5555
```

Pakai skrip ini juga untuk memperbarui. **Jangan pakai `adb install -r`**: launcher J5 menghapus ikon aplikasi yang diperbarui
dengan cara itu. Skrip mencopot versi lama, memasang yang baru, lalu mengembalikan izin HP yang tersimpan.

## 3. Sambungkan

1. Nyalakan hotspot HP (pilih 5 GHz bila J5 bisa menemukannya; di Wi-Fi 2,4 GHz kami hanya mendapat 7 Mbit/s), lalu sambungkan Wi-Fi J5 ke hotspot itu.
2. Buka **Peta J5** di head unit. Pertama kali, ketuk "Pakai alamat hotspot"; setelah itu alamat hotspot dipilih otomatis.
   Kalau J5 dan HP memakai Wi-Fi rumah yang sama, isi alamat IP HP secara manual.
3. Di HP, centang "Selalu izinkan" lalu ketuk "Izinkan".

Tombol Kembali di J5 menjadi tombol Kembali di Maps. Untuk keluar, tekan Home di J5.

### Setelah HP di-restart

> Sudah diuji di mobil dengan restart HP sungguhan dan Android Auto kabel aktif (Galaxy S26 Ultra).

Restart menutup port 5555 di HP. J5 membukanya lagi lewat kabel:

1. Buka kunci HP, nyalakan hotspot, dan tunggu J5 tersambung.
2. Colokkan HP ke port USB mobil, lalu buka **Peta J5**.
3. Kalau J5 bertanya soal akses USB, ketuk **OK**. Kalau HP bertanya soal debugging, centang "Selalu izinkan" lalu ketuk "Izinkan".
4. Setelah peta tampil, kabel boleh dicabut. Di Samsung peta berhenti sekitar satu detik karena ADB ikut di-restart. Port tetap terbuka sampai HP di-restart lagi.

Port USB mobil harus dalam mode biasa (host). Mengaktifkan ADB di J5 bisa mengubahnya; Gesture J5 1.5 ke atas memulihkannya.
Kalau port USB mobil tidak bisa dipakai, buka port dari laptop:

```bash
adb -s NAMA_HP tcpip 5555
```

### Memakai HP lain

> Belum diuji. Sejauh ini hanya Galaxy S26 Ultra yang dicoba.

1. Siapkan HP seperti langkah 1, lalu pasangkan Bluetooth-nya dengan J5.
2. Nyalakan hotspot HP itu dan sambungkan Wi-Fi J5 ke sana.
3. Colokkan HP ke USB mobil, buka **Peta J5**, lalu setujui izin di J5 dan di HP. Laptop tidak diperlukan.
4. Kalau alamatnya salah, ketuk "Pakai alamat hotspot".

Izin tersimpan di tiap HP, jadi beberapa HP bisa dipakai bergantian, satu per satu.

### Saat HP dikunci

- HP tetap terkunci dengan aman, dan peta tetap jalan di J5. Layar J5 gelap sekitar satu detik saat HP terkunci atau dibuka.
- Di Android 15 ke atas panel HP dimatikan. Di Samsung panel masih bisa menyala sebentar di layar kunci.
- Tekan tombol daya untuk menyalakan layar HP. Kalau ada telepon masuk dan layar gelap, tekan tombol daya lagi.
- Selama Peta J5 terbuka, HP tidak benar-benar tidur, jadi baterai lebih cepat habis. Sambungkan ke charger.

## 4. Yang perlu dicatat saat uji

- Merek, tipe, dan versi Android HP
- Peta tampil atau tidak, dan apakah tulisannya cukup besar
- Geser, cubit, dan ketik tujuan
- Jeda antara sentuhan dan gerakan peta
- Apakah peta tetap jalan saat layar HP dimatikan
- Apakah rute tetap jalan di HP setelah keluar dari Peta J5

Kalau gagal, ambil log dari HP:

```bash
adb -s NAMA_HP logcat -d -s PetaJ5
```

## Keamanan

- Selama port 5555 terbuka, perangkat lain di jaringan yang sama bisa meminta akses ke HP. HP tetap meminta persetujuan. **Tolak permintaan yang tidak Anda kenal.**
- Data ADB dan gambar peta tidak terenkripsi. Sambungan gambar hanya diterima dengan token acak yang dikirim lewat ADB.
  Pemilik jaringan tetap bisa mengintip. Pakai hotspot pribadi dengan kata sandi, jangan Wi-Fi umum.
- Restart HP untuk menutup port, atau jalankan:

```bash
adb -s NAMA_HP usb
```

- Untuk mencabut izin J5, pilih "Cabut otorisasi USB debugging" di Opsi developer.
