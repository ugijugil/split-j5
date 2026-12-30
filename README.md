# Split J5 (prototipe)

<p align="center">
  <img src="docs/img/j5-evo-logo.png" alt="Komunitas J5 EVO" width="160">
</p>

<p align="center"><b>Aplikasi ini didedikasikan untuk Komunitas J5 EVO.</b></p>

> **DWYOR (Do With Your Own Risk).** Pakai dengan risiko sendiri. Proyek komunitas, bukan resmi Jaecoo/Chery/Omoda.
> Uji hanya saat mobil parkir, posisi P, rem parkir aktif. Garansi mobil bisa terdampak.
>
> **Dilarang mengkomersilkan aplikasi ini tanpa izin creator.** Aplikasi didedikasikan untuk Komunitas J5 EVO.

Repo: <https://github.com/ugijugil/split-j5>
Rilis (APK siap pasang): <https://github.com/ugijugil/split-j5/releases/latest>

> Baru pertama kali? Baca [PANDUAN.md](PANDUAN.md) untuk langkah pemasangan dan pemakaian berbahasa awam.

Unduh repo:

```bash
git clone https://github.com/ugijugil/split-j5.git
cd split-j5
```

Atau unduh APK siap pasang dari halaman [Rilis](https://github.com/ugijugil/split-j5/releases/latest)
(`split-j5-0.18.apk` dan `ke-android-auto-1.0.apk`).

Menampilkan Google Maps dari HP Android di layar J5, dan bisa disentuh. YouTube dari HP bisa dibuka di bawah peta kapan saja, termasuk saat mobil berjalan.
Suara navigasi tidak dikirim aplikasi ini; suara keluar dari HP, atau dari mobil bila HP
tersambung lewat Bluetooth **dan** sumber Media di J5 adalah Bluetooth. Pilih Bluetooth di Media J5 dulu; dengan begitu musik
dan suara Gemini terdengar dari speaker mobil.

> **Status (30 Desember 2026):** sudah jalan dengan HP Samsung (Android 17) lewat Wi-Fi rumah dan hotspot,
> dan dengan satu HP Android lain lewat kabel USB saja, tanpa hotspot dan Wi-Fi. Semua diuji saat mobil parkir.
> Peta, geser, papan ketik, dan sambung ulang diuji di J5; cubit dan tombol Kembali diuji di HP lewat USB.
> Peta tetap jalan saat HP terkunci juga sudah diuji. Lewat hotspot 2,4 GHz: 50-60 gambar/detik, 4 Mbit/s,
> jeda jaringan 50-110 ms. Pencarian lewat suara Gemini tampil di J5 dan jawabannya terdengar. Belum diuji: hotspot 5 GHz, navigasi saat mobil berjalan, pemakaian lama, dan HP merek lain.

## Cara kerjanya

- Aplikasi hanya dipasang di J5. Di HP tidak ada aplikasi yang dipasang.
- J5 menyambung ke HP lewat ADB, menyalin dirinya ke `/data/local/tmp/split-j5.apk`, lalu menjalankannya sementara.
- Maps dibuka di layar virtual, jadi layar utama HP tetap bisa dipakai.
- Aplikasi lain yang terbuka di layar peta langsung diganti kembali oleh Maps. Ini mencegah video tampil saat mobil berjalan.

- Selama Split J5 terbuka, Android Auto di HP dihentikan. Kalau tidak, Maps hanya menampilkan daftar arah tanpa peta.
  Setelah Split J5 ditutup, Android Auto boleh tersambung lagi; mungkin kabelnya perlu dicolok ulang.
- J5 memutus Bluetooth media selama Android Auto aktif. Split J5 menyambungkannya lagi ke mobil yang terakhir tersambung,
  kecuali HP sedang memakai headset lain.
- Tautan peta yang dibuka di HP, misalnya hasil pencarian Gemini, diteruskan ke Maps di J5. Untuk itu, selama Split J5
  tampil, Android memberi tahu aplikasi ini setiap kali ada aplikasi dibuka di HP. Selain tautan Maps, semuanya langsung
  diizinkan dan tidak dicatat.

## Yang dibutuhkan

- HP Android 11 atau lebih baru, dengan Google Maps. Android 13 ke atas disarankan supaya tetap jalan saat HP terkunci.
- Laptop, hanya untuk memasang aplikasi di J5.
- Kabel USB data ke port USB mobil. Hotspot hanya diperlukan kalau ingin tanpa kabel.
- Mobil **parkir, posisi P, rem parkir aktif** selama pemasangan dan pengujian.

## 1. Siapkan HP

1. Buka Setelan > Tentang ponsel, lalu ketuk "Nomor build" tujuh kali.
2. Buka Opsi developer, lalu aktifkan "USB debugging". Di Xiaomi/Redmi/POCO aktifkan juga "USB debugging (Security settings)", karena tanpa itu sentuhan ditolak.
   Di Samsung, matikan dulu "Pemblokir Otomatis" (Auto Blocker) bila menunya abu-abu.

## 2. Pasang di J5

```bash
./pasang.sh IP_J5:5555
```

Pakai skrip ini juga untuk memperbarui. **Jangan pakai `adb install -r`**: launcher J5 menghapus ikon aplikasi yang diperbarui
dengan cara itu. Skrip mencopot versi lama, memasang yang baru, lalu mengembalikan izin HP yang tersimpan.

## 3. Sambungkan

### Lewat kabel, tanpa hotspot

1. Pasangkan Bluetooth HP dengan J5 supaya suaranya keluar dari mobil.
2. Buka kunci HP, lalu colokkan ke port USB mobil. Kabel harus tetap terpasang.
3. Split J5 terbuka sendiri. Bila J5 meminta izin memakai perangkat USB, ketuk **OK**.
4. Di HP, centang "Selalu izinkan" lalu ketuk "Izinkan" (hanya pertama kali).

J5 tetap mencoba membuka Android Auto dari kabel yang sama. Pada 20 detik pertama setelah HP dicolok atau Android Auto dihentikan,
Split J5 kembali ke depan sendiri bila yang menutupinya Android Auto, paling banyak enam kali. Izinnya ("tampil di atas aplikasi
lain" dan "akses penggunaan") diberikan oleh `pasang.sh`.

Tombol Home J5 hanya menyembunyikan peta. Sambungan ke HP dijaga, karena memutusnya membuat J5 membuka Android Auto.

**Memakai Android Auto:** ketuk ikon **Ke Android Auto** di layar utama J5 (aplikasi kecil, ikut terpasang oleh `pasang.sh`). HP melepas USB sebentar, lalu J5 membuka Android Auto.
Untuk kembali, buka Split J5. Bila HP dicabut dan dicolok lagi setelah lebih dari satu menit, Split J5 yang terbuka.

> Versi 0.11 sudah dicoba pengguna di mobil lewat kabel pada 27 Desember 2026: semua berhasil.

### Lewat hotspot, tanpa kabel

1. Nyalakan hotspot HP (pilih 5 GHz bila J5 bisa menemukannya), lalu sambungkan Wi-Fi J5 ke hotspot itu.
2. Buka **Split J5**. Kalau alamatnya salah, ketuk "Pakai alamat hotspot".
   Kalau J5 dan HP memakai Wi-Fi rumah yang sama, isi alamat IP HP secara manual.
3. Di HP, centang "Selalu izinkan" lalu ketuk "Izinkan".

Tombol Kembali di J5 menjadi tombol Kembali di Maps. Untuk keluar, tekan Home di J5.

### YouTube di bawah peta (split)

1. Ketuk **Buka YouTube** di bilah bawah peta.
2. Ketuk **Tutup YouTube** untuk kembali ke peta penuh. Tombol Kembali J5 berlaku untuk bagian yang terakhir disentuh.

3. Ketuk **Perbesar peta** supaya peta memakai dua pertiga layar, atau **Sama besar** untuk membagi dua. Ketuk **Kiri-kanan**
   supaya peta di kiri dan YouTube di kanan, atau **Atas-bawah** untuk kembali. Pilihan terakhir diingat.

- YouTube bisa dibuka dan ditutup kapan saja, termasuk saat mobil sedang berjalan.
- Saat YouTube dibuka, J5 memilih Bluetooth sebagai sumber suara dan memutar media terakhir di HP. Tanpa itu J5 menjeda HP terus-menerus.
- Bila gambar video hitam tetapi suaranya jalan, buka video lain. Ini terlihat sekali saat uji dan sebabnya belum diketahui.

> Versi 0.12 diuji 28 Desember 2026 saat parkir, HP Samsung (Android 17) lewat kabel, HP terkunci. Pembaca posisi P yang sengaja
> dibekukan menutup YouTube dalam 1,1 detik; yang dimatikan, sekitar 0,1 detik. Pengguna juga memindahkan tuas keluar dari P: YouTube langsung tertutup.
> Dengan HP terbuka, split dibuka tiga kali dan selalu tampil. Menurut pengguna, HP tetap normal dan suara keluar dari mobil.
> Saat navigasi aktif dan mobil diam, peta di split terukur sekitar 13 gambar/detik karena petanya hampir tidak berubah: sekitar 10 di
> antaranya pengulangan gambar yang sama (tiap 100 ms). Begitu peta bergerak, angkanya naik sampai 52 dengan video tetap 23.
> **Belum diuji:** kelancaran peta saat mobil berjalan dan pemakaian lama.

> Versi 0.13 diuji 28 Desember 2026 saat parkir lewat kabel: ukuran diganti berulang kali tanpa membuka ulang video, dan YouTube tetap
> tertutup saat pembaca posisi P dimatikan. Daftar video YouTube pada ukuran kecil belum dilihat; yang diuji video layar penuh.

> Versi 0.15, split lewat hotspot 2,4 GHz: video 23-29 dan peta umumnya 27-43 gambar/detik, jeda jaringan rata-rata 50-460 ms. Sebelumnya
> 1-9 gambar/detik dengan jeda sampai 2,5 detik, karena HP mengirim lebih banyak daripada kemampuan hotspot. Sekarang kualitas gambar
> turun otomatis saat jaringan tersendat dan naik lagi saat lancar. **Untuk split tanpa kabel, pilih hotspot 5 GHz**; J5 menangkap jaringan 5 GHz.
> Versi ini juga memastikan YouTube dijeda saat ditutup, termasuk bila videonya sedang memuat. Pengguna memastikan split lancar
> dan suaranya berhenti.

> Versi 0.16 menambah susunan kiri-kanan, diuji saat parkir: berganti susunan beberapa kali, pilihan diingat, dan YouTube tertutup
> saat pembaca posisi P dimatikan. Menyentuh peta dan YouTube pada susunan ini belum diuji. Lebar selalu dibagi dua.
> Uji ini lewat hotspot 5 GHz: saat split, peta 24-59 dan video 27-56 gambar/detik, jeda jaringan rata-rata 2-17 ms.

> Versi 0.17 memperbaiki layar YouTube yang hampir hitam, yang muncul bila YouTube di HP sedang berupa jendela kecil. Diuji 28 Desember 2026
> saat parkir lewat kabel: saat split, video 29-32 dan peta umumnya 25-59 gambar/detik, jeda rata-rata 0-11 ms. Ganti susunan dan ukuran, YouTube
> dijeda saat ditutup, dan pengaman parkir juga lolos. Bila jendelanya tetap kecil, YouTube ditutup paksa lalu dibuka lagi; jalan cadangan ini belum pernah terpakai.

> Versi 0.18 mengganti nama aplikasi menjadi **Split J5** dan ikonnya. YouTube kini bisa dibuka dan ditutup kapan saja, tanpa menunggu posisi P.
> Mode saku diperbaiki: layar HP tetap mati setelah tombol daya ditekan dan menyala normal saat ditekan lagi.

### Setelah HP di-restart

> Sudah diuji di mobil dengan restart HP sungguhan dan Android Auto kabel aktif (HP Samsung Android 17).

Lewat kabel tidak ada langkah tambahan. Untuk hotspot, restart menutup port 5555 di HP dan J5 membukanya lagi lewat kabel:

1. Buka kunci HP, nyalakan hotspot, dan tunggu J5 tersambung.
2. Colokkan HP ke port USB mobil, lalu buka **Split J5**.
3. Kalau J5 bertanya soal akses USB, ketuk **OK**. Kalau HP bertanya soal debugging, centang "Selalu izinkan" lalu ketuk "Izinkan".
4. Setelah peta tampil, kabel boleh dicabut. Di Samsung peta berhenti sekitar satu detik karena ADB ikut di-restart. Port tetap terbuka sampai HP di-restart lagi.

Port USB mobil harus dalam mode biasa (host). Mengaktifkan ADB di J5 bisa mengubahnya; pulihkan dengan perintah di [PANDUAN.md](PANDUAN.md#43-catatan-penting-tentang-enable-adb).
Kalau port USB mobil tidak bisa dipakai, buka port dari laptop:

```bash
adb -s NAMA_HP tcpip 5555
```

### Memakai HP lain

Siapkan HP seperti langkah 1, lalu sambungkan lewat kabel. Laptop tidak diperlukan. Izin tersimpan di tiap HP,
jadi beberapa HP bisa dipakai bergantian, satu per satu.

### Saat HP dikunci

- HP tetap terkunci dengan aman, dan peta tetap jalan di J5. Layar J5 gelap sekitar satu detik saat HP terkunci atau dibuka.
- Di Android 15 ke atas panel HP dimatikan. Di Samsung panel masih bisa menyala sebentar di layar kunci.
- Tekan tombol daya untuk menyalakan layar HP. Kalau ada telepon masuk dan layar gelap, tekan tombol daya lagi.
- Selama Split J5 terbuka, HP tidak benar-benar tidur, jadi baterai lebih cepat habis. Sambungkan ke charger.

## 4. Yang perlu dicatat saat uji

- Merek, tipe, dan versi Android HP
- Peta tampil atau tidak, dan apakah tulisannya cukup besar
- Geser, cubit, dan ketik tujuan
- Jeda antara sentuhan dan gerakan peta
- Apakah peta tetap jalan saat layar HP dimatikan
- Apakah rute tetap jalan di HP setelah keluar dari Split J5

Kalau gagal, ambil log dari HP:

```bash
adb -s NAMA_HP logcat -d -s SplitJ5
```

## Keamanan

- Jangan mengubah setelan lain di menu Engineering J5 selain yang disebutkan di panduan.
- Lewat kabel, port jaringan HP tidak dibuka dan gambar peta tidak lewat Wi-Fi. Ini cara yang paling aman.
- Selama port 5555 terbuka, perangkat lain di jaringan yang sama bisa meminta akses ke HP. HP tetap meminta persetujuan. **Tolak permintaan yang tidak Anda kenal.**
- Data ADB dan gambar peta tidak terenkripsi. Sambungan gambar hanya diterima dengan token acak yang dikirim lewat ADB.
  Pemilik jaringan tetap bisa mengintip. Pakai hotspot pribadi dengan kata sandi, jangan Wi-Fi umum.
- Restart HP untuk menutup port, atau jalankan:

```bash
adb -s NAMA_HP usb
```

- Untuk mencabut izin J5, pilih "Cabut otorisasi USB debugging" di Opsi developer.

## Lisensi dan Komunitas

- Aplikasi didedikasikan untuk **Komunitas J5 EVO**.
- **Dilarang mengkomersilkan aplikasi ini tanpa izin creator.**
- Kode berlisensi MIT ([LICENSE](LICENSE)); lihat juga lisensi pihak ketiga di bawah.

## Lisensi pihak ketiga

Ikon tombol berasal dari [Phosphor Icons](https://phosphoricons.com), lisensi MIT ([salinan](LICENSE-phosphor.txt)).
