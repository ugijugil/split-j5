# Panduan Pengguna — Split J5

<p align="center">
  <img src="docs/img/j5-evo-logo.png" alt="Komunitas J5 EVO" width="140">
</p>

<p align="center"><b>Didedikasikan untuk Komunitas J5 EVO.</b></p>

> **DWYOR (Do With Your Own Risk).** Pakai dengan risiko sendiri. Proyek komunitas, bukan resmi Jaecoo/Chery/Omoda.
> Uji hanya saat mobil parkir, posisi P, rem parkir aktif. Garansi mobil bisa terdampak.
>
> **Dilarang mengkomersilkan aplikasi ini tanpa izin creator.** Aplikasi didedikasikan untuk Komunitas J5 EVO.

Versi dokumen: 1.0 (30 Desember 2026)
Untuk: pemilik Jaecoo J5 EV dan pengguna umum

> Panduan ini ditulis untuk pengguna awam. Istilah teknis dijelaskan di dalam tanda kurung.
> Proyek komunitas, bukan dokumen resmi Jaecoo/Chery/Omoda.

## Daftar Isi

1. [Tentang Split J5](#1-tentang-split-j5)
2. [Yang Perlu Disiapkan](#2-yang-perlu-disiapkan)
3. [Persiapan HP Android](#3-persiapan-hp-android)
4. [Persiapan Head Unit J5](#4-persiapan-head-unit-j5)
5. [Memasang Split J5 di Head Unit](#5-memasang-split-j5-di-head-unit) — termasuk cara memasang dengan bantuan AI (Claude Desktop, Codex, Gemini/Antigravity)
6. [Cara Menggunakan Split J5](#6-cara-menggunakan-split-j5)
7. [Saat HP Dikunci atau Di-restart](#7-saat-hp-dikunci-atau-di-restart)
8. [Mengganti atau Menambah HP](#8-mengganti-atau-menambah-hp)
9. [Pertanyaan yang Sering Diajukan](#9-pertanyaan-yang-sering-diajukan)
10. [Keamanan](#10-keamanan)
11. [Catatan Uji dan Sumber](#11-catatan-uji-dan-sumber)

---

## 1. Tentang Split J5

Split J5 menampilkan Google Maps dari HP Android ke layar head unit J5. Layar di J5 bisa
digeser, diketuk, dan dipakai mencari tujuan seperti layar HP biasa.

Saat mobil berhenti atau berjalan, YouTube juga bisa dibuka di bawah atau di samping peta.
HP tetap bisa dipakai untuk hal lain.

Hal yang perlu diketahui:

- Aplikasi hanya dipasang di head unit J5, bukan di HP.
- HP harus Android 11 atau lebih baru. Android 13 ke atas disarankan agar peta tetap jalan saat HP dikunci.
- iPhone belum didukung.
- Suara navigasi keluar dari HP, atau dari speaker mobil bila HP tersambung Bluetooth dan
  sumber Media di J5 memakai Bluetooth.

---

## 2. Yang Perlu Disiapkan

### Alat dan bahan

- Mobil Jaecoo J5 EV dalam keadaan **parkir, posisi P, rem parkir aktif, dan mobil ON**.
- HP Android dengan Google Maps dan YouTube terpasang.
- Kabel USB data (bukan kabel untuk mengisi daya saja) bila ingin memakai mode kabel.
- Hotspot pribadi dari HP bila ingin memakai mode tanpa kabel. Gunakan 5 GHz bila J5 bisa menangkapnya.
- Laptop dengan Android SDK / `adb` untuk pemasangan pertama. Setelah terpasang, laptop tidak diperlukan lagi.
- Koneksi internet di HP untuk Google Maps dan YouTube.

### Prasyarat

- Head unit J5 sudah bisa masuk menu Engineering dan opsi **Enable ADB** bisa dinyalakan.
- Kode sandi menu Engineering diketahui. Pada firmware yang diuji, sandinya adalah 6 digit terakhir **SOC Version**.
- Bluetooth HP sudah dipasangkan ke J5 bila ingin suara keluar dari speaker mobil.

> **Penting:** Mobil harus dalam kondisi parkir, posisi P, rem parkir aktif selama pemasangan dan pengujian.
> Jangan mengubah setelan lain di menu Engineering selain yang disebutkan di panduan ini.

---

## 3. Persiapan HP Android

Langkah ini sama untuk sebagian besar merek HP. Tampilan menu bisa sedikit berbeda.

1. Buka **Setelan** (Settings) di HP.
2. Cari menu **Tentang ponsel** (About phone).
3. Ketuk **Nomor build** (Build number) tujuh kali sampai muncul pesan "Anda sekarang menjadi pengembang"
   atau "Developer mode has been enabled".
4. Kembali ke **Setelan**, lalu buka **Sistem** > **Opsi developer** (Developer options).
5. Aktifkan **USB debugging**.

   [Screenshot: menu Opsi developer dengan sakelar USB debugging menyala]

6. Khusus Xiaomi/Redmi/POCO: aktifkan juga **USB debugging (Security settings)**.
   Tanpa itu, sentuhan dari J5 bisa ditolak.
7. Khusus Samsung: matikan **Pemblokir Otomatis** (Auto Blocker) bila menunya abu-abu.
8. Bila muncul permintaan izin debugging saat HP disambungkan ke J5, centang **Selalu izinkan**
   lalu ketuk **Izinkan**. Ini hanya muncul sekali untuk tiap HP.

---

## 4. Persiapan Head Unit J5

Menu Engineering J5 bisa dibuka dari menu setelan mobil. Langkah berikut berasal dari panduan komunitas
dan sudah berhasil di firmware **T13J.00.04.17.07**. Tampilan bisa berbeda di firmware lain.

### 4.1 Siapkan mobil dan jaringan

1. Parkir mobil, posisi **P**, rem parkir aktif, mesin/mobil tetap **ON**.
2. Lepas semua kabel USB dari head unit.
3. Nyalakan hotspot pribadi di HP. Sambungkan laptop ke hotspot yang sama.
4. Nyalakan Wi-Fi di J5, lalu sambungkan J5 ke hotspot yang sama.
5. Ketuk nama jaringan hotspot di menu Wi-Fi J5 untuk melihat **alamat IP head unit**.
   Catat alamat itu, misalnya `192.168.43.20` (alamat bisa berbeda di mobil Anda).

### 4.2 Masuk mode Engineering

1. Di layar J5, buka **Settings** (Setelan).
2. Masuk ke **System**.
3. Ketuk judul **Version information** sebanyak **10 kali** sampai menu Engineering muncul.
4. Di halaman Version information, ketuk **APP Version** sebanyak **10 kali**.
5. Ketika diminta kata sandi, masukkan **6 digit terakhir SOC Version**. Lihat SOC Version di halaman
   yang sama.

   [Screenshot: halaman Version information — posisi SOC Version dan menu APP Version]

6. Buka menu **Debug**.
7. Nyalakan **Enable ADB**. Jangan ubah opsi lain di menu ini.
8. Kembali ke menu Wi-Fi untuk memastikan J5 masih tersambung ke hotspot dan alamat IP sudah dicatat.

### 4.3 Catatan penting tentang Enable ADB

- ADB di J5 yang diuji memberi akses penuh tanpa kata sandi. Siapa pun yang tersambung ke jaringan
  yang sama bisa mengendalikan head unit. Gunakan hotspot pribadi, bukan Wi-Fi umum.
- **Enable ADB bisa membuat Android Auto lewat kabel gagal tersambung**, karena port USB berpindah ke
  mode perangkat. Untuk memakai Split J5 lewat kabel, port USB harus kembali ke mode host (pembaca perangkat USB).
  Jalankan perintah berikut lewat ADB:

    ```bash
    adb -s IP_J5:5555 shell "echo host > /sys/class/usb_role/31220000.dwc3-role-switch/role"
    ```

    Efek perintah ini hilang setelah reboot. Ulangi bila perlu.
- Setelah pemasangan selesai, matikan **Enable ADB** bila tidak memakai aplikasi lain yang membutuhkannya.
  Ini juga mengurangi risiko keamanan. Bila Android Auto kabel masih bermasalah, lakukan reboot atau
  pulihkan mode port dengan cara di atas.

---

## 5. Memasang Split J5 di Head Unit

Pemasangan dilakukan dari laptop, hanya sekali. Pastikan J5 dan laptop tersambung ke hotspot yang sama.

### 5.1 Sambungkan ADB ke J5

Buka Terminal di laptop, lalu jalankan:

```bash
adb connect IP_J5:5555
```

Ganti `IP_J5` dengan alamat IP head unit dari langkah 4.1.

Bila muncul permintaan persetujuan di layar J5, ketuk setuju. Pada firmware yang diuji biasanya
tidak ada permintaan persetujuan.

Cek sambungan:

```bash
adb devices
```

Alamat `IP_J5:5555` harus muncul dengan status `device`.

### 5.2 Jalankan pemasang

Dari folder proyek Split J5, jalankan:

```bash
./pasang.sh IP_J5:5555
```

> Bila belum punya repo dan tidak ingin build sendiri, unduh `split-j5-0.18.apk` dan `ke-android-auto-1.0.apk`
> dari halaman [Rilis Split J5](https://github.com/ugijugil/split-j5/releases/latest), taruh keduanya di folder repo
> (ganti `split-j5.apk` dan `ke-android-auto.apk` bila perlu), lalu jalankan `./pasang.sh IP_J5:5555`.

Skrip akan menanyakan:

```text
Mobil parkir, posisi P, rem parkir aktif? (y/t)
```

Ketik `y` lalu tekan Enter.

Tunggu sampai muncul:

```text
Selesai. Ikon Split J5 dan Ke Android Auto ada di layar utama.
```

Ikon **Split J5** dan **Ke Android Auto** akan muncul di layar utama J5.

> Jangan memasang lewat `adb install -r`. Launcher J5 menghapus ikon aplikasi yang diperbarui dengan cara itu.
> Gunakan `./pasang.sh` agar ikon dan izin tetap benar.

### 5.3 Memasang dengan bantuan AI (opsional)

Bila Anda memakai asisten AI di laptop — **Claude Desktop, Codex, Gemini, Antigravity**, atau sejenisnya —
Anda bisa meminta AI menjalankan langkah pemasangan untuk Anda. Caranya:

1. Unduh repo Split J5 bila belum ada, lalu buka foldernya di asisten AI tersebut. Contoh lewat Terminal:

   ```bash
   git clone https://github.com/ugijugil/split-j5.git
   cd split-j5
   ```

   Bila repo dipasang di tempat lain (misalnya GitLab), ganti alamat di atas dengan URL repo Anda.
2. Pastikan laptop sudah tersambung ke hotspot yang sama dengan J5 dan alamat IP J5 sudah diketahui.
3. Salin pesan berikut. Ganti `IP_J5` dengan alamat IP head unit, dan ganti `URL_REPO` dengan
   alamat repo Split J5 (misalnya `https://github.com/ugijugil/split-j5.git`):

   ```text
   Saya mau memasang aplikasi Split J5 ke head unit Jaecoo J5.
   Repo: URL_REPO
   Alamat IP head unit: IP_J5 (port 5555).
   Mobil sudah parkir, posisi P, rem parkir aktif, dan "Enable ADB" di head unit sudah menyala.

   Tolong lakukan:
   1. Pastikan folder repo Split J5 ada di laptop. Kalau belum ada, unduh dari URL_REPO
      (git clone URL_REPO), lalu masuk ke foldernya.
   2. Cek apakah "adb" tersedia di laptop. Kalau belum ada, beri tahu saya cara memasangnya
      (Android SDK platform-tools) tanpa mengubah repo.
   3. Jalankan: adb connect IP_J5:5555
   4. Jalankan: adb devices — pastikan IP_J5:5555 berstatus "device". Kalau belum, bantu saya
      mencari penyebabnya (hotspot sama, IP benar, Enable ADB menyala).
   5. Jalankan: ./pasang.sh IP_J5:5555 — pertanyaan "Mobil parkir, posisi P, rem parkir aktif? (y/t)"
      dijawab "y".
   6. Pastikan output akhirnya "Selesai. Ikon Split J5 dan Ke Android Auto ada di layar utama."
   7. Jangan menjalankan "adb install -r", dan jangan mengubah file di repo selain yang perlu.
   8. Kalau ada error, tunjukkan pesan error lengkapnya dan sarankan langkah berikutnya.
   ```

4. Baca dan setujui setiap perintah yang ditawarkan AI sebelum dijalankan.
5. Setelah selesai, cek layar utama J5: ikon **Split J5** dan **Ke Android Auto** harus muncul.

> **Perhatian:** AI bisa menjalankan perintah di laptop Anda. Pastikan folder kerja benar, periksa
> perintahnya sebelum disetujui, dan jangan pernah menempelkan kata sandi, token, atau data pribadi
> ke percakapan AI. AI hanya membantu menjalankan perintah; persiapan mobil, HP, dan head unit di
> bagian 3 dan 4 tetap Anda lakukan sendiri.

### 5.4 Setelah terpasang

- Laptop boleh diputuskan. Pemasangan tidak perlu diulang saat HP berganti.
- Untuk memperbarui aplikasi nanti, jalankan `./pasang.sh IP_J5:5555` lagi.

---

## 6. Cara Menggunakan Split J5

Ada dua cara memakai Split J5: lewat kabel USB (paling aman dan disarankan) atau lewat hotspot Wi-Fi.

### 6.1 Lewat kabel USB (disarankan)

1. Pasangkan Bluetooth HP ke J5 terlebih dahulu.
2. Di J5, pilih sumber Media **Bluetooth** agar suara dari HP keluar ke speaker mobil.
3. Buka kunci HP.
4. Colokkan HP ke port USB mobil dengan kabel USB data.
5. Split J5 akan terbuka sendiri. Bila J5 meminta izin memakai perangkat USB, ketuk **OK**.
6. Di HP, centang **Selalu izinkan** lalu ketuk **Izinkan** (hanya pertama kali).

Bila Split J5 tidak terbuka otomatis, ketuk ikon **Split J5** di layar utama J5.

> **Perhatian:** Bila port USB mobil tidak membaca HP setelah Enable ADB dinyalakan, lihat bagian 4.3.
> Port harus dalam mode host. Kabel juga harus kabel USB data, bukan kabel charger saja.

[Gambar: ikon Split J5 dan Ke Android Auto di layar utama J5]

### 6.2 Lewat hotspot Wi-Fi (tanpa kabel)

1. Nyalakan hotspot pribadi di HP. Pilih 5 GHz bila J5 bisa menangkapnya.
2. Sambungkan Wi-Fi J5 ke hotspot tersebut.
3. Buka ikon **Split J5** di J5.
4. Bila alamat HP salah, ketuk **Pakai alamat hotspot**.
   Bila J5 dan HP memakai Wi-Fi rumah yang sama, isi alamat IP HP secara manual.
5. Di HP, centang **Selalu izinkan** lalu ketuk **Izinkan**.

Mode ini membutuhkan internet di HP untuk Google Maps dan YouTube. Kualitas gambar bisa
turun otomatis saat jaringan lambat.

### 6.3 Menggunakan peta

- **Geser peta:** sentuh dan geser di layar J5.
- **Perbesar/perkecil:** cubit dengan dua jari.
- **Kembali:** tombol Kembali di J5 menjadi tombol Kembali di Google Maps.
- **Keluar:** tekan tombol Home di J5. Peta hanya disembunyikan; sambungan ke HP tetap dijaga.

Bila HP terkunci, peta tetap jalan di J5.

### 6.4 Membuka YouTube di bawah atau samping peta

YouTube bisa dibuka kapan saja, termasuk saat mobil berjalan.

1. Ketuk tombol **Buka YouTube** di bilah bawah peta.
2. Ketuk **Tutup YouTube** untuk kembali ke peta penuh.
3. Ketuk **Perbesar peta** agar peta memakai dua pertiga layar, atau **Sama besar** untuk membagi dua.
4. Ketuk **Kiri-kanan** bila ingin peta di kiri dan YouTube di kanan. Ketuk **Atas-bawah** untuk kembali.
   Pilihan terakhir diingat.

Tombol Kembali J5 berlaku untuk bagian yang terakhir Anda sentuh.

> **Perhatian:** Jangan menonton video saat mengemudi. Letak layar tengah J5 ada di pandangan pengemudi.

[Gambar: layar Split J5 dengan peta, tombol Buka YouTube, Perbesar peta, dan Kiri-kanan]

### 6.5 Suara

- Suara navigasi keluar dari HP, atau dari speaker mobil bila HP tersambung Bluetooth dan sumber Media J5 adalah Bluetooth.
- Saat YouTube dibuka, J5 memilih Bluetooth sebagai sumber suara dan memutar media terakhir di HP.
- Bila gambar video hitam tetapi suaranya tetap jalan, buka video lain. Sebabnya belum diketahui.

### 6.6 Berpindah ke Android Auto

1. Ketuk ikon **Ke Android Auto** di layar utama J5.
2. HP akan melepas sambungan USB sebentar, lalu J5 membuka Android Auto.
3. Untuk kembali ke Split J5, buka ikon **Split J5**.
4. Bila HP dicabut dan dicolok lagi setelah lebih dari satu menit, Split J5 akan terbuka.

---

## 7. Saat HP Dikunci atau Di-restart

### Saat HP dikunci

- HP tetap terkunci dengan aman, dan peta tetap jalan di J5.
- Layar J5 sempat gelap sekitar satu detik saat HP dikunci atau dibuka.
- Tekan tombol daya HP untuk menyalakan layar HP. Tekan sekali untuk mematikan panel HP,
  tekan lagi untuk menyalakan.
- Di Android 15 ke atas panel HP dimatikan. Di Samsung panel masih bisa menyala sebentar di layar kunci.
- Selama Split J5 terbuka, HP tidak benar-benar tidur, jadi baterai lebih cepat habis. Sambungkan HP ke charger.

### Setelah HP di-restart

- **Lewat kabel:** tidak ada langkah tambahan.
- **Lewat hotspot:** restart menutup port 5555 di HP. J5 akan membukanya lagi lewat kabel:
  1. Buka kunci HP, nyalakan hotspot, dan tunggu J5 tersambung.
  2. Colokkan HP ke port USB mobil, lalu buka **Split J5**.
  3. Ketuk **OK** bila J5 meminta akses USB. Di HP, centang **Selalu izinkan** lalu ketuk **Izinkan**.
  4. Setelah peta tampil, kabel boleh dicabut. Port tetap terbuka sampai HP di-restart lagi.

---

## 8. Mengganti atau Menambah HP

Setiap HP disiapkan seperti di bagian 3. Lalu sambungkan lewat kabel. Izin tersimpan di masing-masing HP,
jadi beberapa HP Android bisa dipakai bergantian, satu per satu.

---

## 9. Pertanyaan yang Sering Diajukan

**T: Kenapa Split J5 tidak terbuka walau HP sudah dicolok?**
J: Periksa kabel USB data, pastikan HP sudah dibuka kuncinya dan USB debugging aktif. Di J5, ketuk ikon
**Split J5** dan setujui permintaan akses USB. Bila baru menyalakan Enable ADB, lihat bagian 4.3 soal mode port USB.

**T: Kenapa HP tidak terdeteksi di laptop saat memasang?**
J: Pastikan laptop dan J5 memakai hotspot yang sama, alamat IP J5 benar, dan Enable ADB di J5 menyala.
Coba `adb connect IP_J5:5555` lalu `adb devices`.

**T: Kenapa sentuhan di J5 tidak berpengaruh ke HP?**
J: Di Xiaomi/Redmi/POCO, aktifkan **USB debugging (Security settings)**. Di HP lain, cabut lalu colok ulang
kabel dan pilih **Selalu izinkan**.

**T: Kenapa video YouTube hitam tetapi suara jalan?**
J: Buka video lain. Ini masalah yang kadang muncul dan belum diketahui penyebab pastinya.

**T: Apakah YouTube masih harus menunggu posisi P?**
J: Tidak. Sejak versi 0.18, YouTube bisa dibuka dan ditutup kapan saja, termasuk saat mobil berjalan.

**T: Kenapa peta berhenti saat HP dikunci?**
J: Gunakan Android 13 atau lebih baru. Di versi lebih lama peta bisa berhenti saat HP terkunci.

**T: Apakah bisa dipakai dengan iPhone?**
J: Belum. Split J5 saat ini hanya untuk HP Android.

**T: Apakah perlu laptop setiap kali memakai Split J5?**
J: Tidak. Laptop hanya untuk pemasangan pertama atau pembaruan aplikasi.

**T: Bagaimana mengambil log untuk laporan masalah?**
J: Dari laptop, sambungkan ke HP lalu jalankan:

```bash
adb -s NAMA_HP logcat -d -s SplitJ5
```

Sertakan merek/tipe HP, versi Android, dan versi firmware J5 saat melapor.

---

## 10. Keamanan

- **Jangan mengubah setelan lain di menu Engineering J5** selain yang disebutkan di panduan ini.
- **Lewat kabel** adalah cara paling aman: port jaringan HP tidak dibuka dan gambar peta tidak lewat Wi-Fi.
- **Enable ADB di J5 memberi akses penuh tanpa kata sandi** pada unit yang diuji. Pakai hotspot pribadi,
  jangan Wi-Fi umum. Matikan Enable ADB setelah selesai memasang.
- Selama port ADB terbuka, perangkat lain di jaringan yang sama bisa meminta akses. Tolak permintaan
  yang tidak Anda kenal.
- Data ADB dan gambar peta tidak terenkripsi. Gunakan hotspot pribadi dengan kata sandi.
- Untuk menutup port ADB di HP, restart HP atau jalankan:

  ```bash
  adb -s NAMA_HP usb
  ```

- Untuk mencabut izin J5 di HP, pilih **Cabut otorisasi USB debugging** di Opsi developer.
- Untuk menutup ADB di J5, matikan **Enable ADB** di menu Engineering.

---

## 11. Catatan Uji dan Sumber

- Langkah menu Engineering dan Enable ADB berasal dari panduan komunitas
  [japp.cloud](https://japp.cloud/en/tutorial/).
- Diuji pada Jaecoo J5 EV firmware `T13J.00.04.17.07` (Android 12, head unit SemiDrive X9H).
- Split J5 0.18 diuji dengan HP Samsung Android 17 lewat kabel dan hotspot. Versi sebelumnya juga diuji
  dengan HP Android lain lewat kabel.
- Untuk detail teknis, riwayat versi, dan pengembangan, lihat [README.md](README.md).

## 12. Lisensi dan Komunitas

- Aplikasi didedikasikan untuk **Komunitas J5 EVO**.
- **Dilarang mengkomersilkan aplikasi ini tanpa izin creator.**
- Kode berlisensi MIT ([LICENSE](LICENSE)).
