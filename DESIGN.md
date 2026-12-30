# Acuan desain BloodWave

Gunakan [BloodWave.figcraft](docs/design/BloodWave.figcraft) sebagai acuan visual untuk
desktop, Android, dan iOS. Berkas ini diadaptasi dari desain Voidwave Apple yang
diberikan untuk proyek ini. Tampilan di bawah adalah rancangan. Data lagu, gambar
sampul, riwayat, dan rekomendasi di dalamnya merupakan contoh.

[![Beranda BloodWave di desktop dan ponsel](docs/design/BloodWave-Home.png)](docs/design/BloodWave-Home.png)

## Mulai dari FigCraft

| Halaman | Kegunaan |
| --- | --- |
| 01 / Mobile + Desktop | Mulai dari alur Desktop dan Mobile. Bandingkan Beranda, Cari, Pustaka, pemutar, antrean, dan layar detail. |
| 02 / Lebar adaptif | Cek perubahan lebar, teks besar, antrean satu lagu, pencarian kosong, dan kegagalan koneksi. |
| 03 / Komponen | Pakai kembali komponen dan variannya. Isi properti `Judul` dan `Detail` untuk setiap baris pilihan cepat. |
| 04 / Panduan BloodWave | Lihat contoh warna, tipografi, kontrol pemutar, dan ukuran acuan. |

Jika tata letak berubah, perbarui komponen utama dan layar terkait. Ekspor ulang
frame `Desktop / Beranda · 1440 × 832` dan `Mobile / Beranda · 412 × 892`
bersama sebagai `docs/design/BloodWave-Home.png`, skala 1×.

Ikon vektor FigCraft diekspor sebagai SVG ke `docs/design/icons/`. WaveUI
(`src/waveui/components/icons.blood`) dan `GlyphView` Android memakai path dari
SVG tersebut; setelah mengganti SVG, jalankan
`node scripts/design/build_waveui_icons.mjs`.

## Beranda

1. **Pencarian.** Tampilkan kolom pencarian di desktop dan tombol cari di sisi
   kanan logo pada ponsel. Pertahankan akses ke Beranda, Cari, dan Pustaka.
2. **Suasana.** Mulai dengan **Semua**. Tampilkan pilihan yang lain dalam satu
   baris yang bisa digeser. Gunakan kategori yang tersedia dari penyedia musik.
3. **Dengarkan lagi.** Gunakan riwayat putar milik pengguna. Utamakan sampul
   persegi, judul, dan artis. Pasangkan warna judul aktif dengan ikon gelombang
   pada satu sampul. Tautan **Antrean** membuka daftar putar saat ini.
4. **Pilihan cepat.** Susun tiga lagu per kolom, dari atas ke bawah. Gunakan
   sampul 48 × 48, judul, artis, durasi, dan menu tindakan terpisah. Memilih
   lagu memulai pemutaran. Memilih menu tidak mengganti lagu.
5. **Pemutar.** Urutan kontrol di desktop dan pemutar penuh ponsel: **Acak**,
   **Sebelumnya**, **Putar/Jeda**, **Berikutnya**, **Ulangi**. Tampilkan titik
   merah di bawah ikon mode aktif. Pada contoh satu lagu, sembunyikan
   Sebelumnya dan Berikutnya. Pemutar mini ponsel tetap di atas navigasi bawah.
6. **Pemutar mini desktop.** Letakkan progres di tepi atas bilah, sampul dan
   identitas lagu di kiri, kontrol putar di tengah, lalu waktu, lirik,
   antrean dan volume di kanan. Tombol putar berwarna putih. Gunakan komponen
   volume 160 × 48 atau 128 × 48 pada lebar 768. Contoh menunjukkan volume
   80%. Saat antrean dibuka, perkecil area konten di atas bilah.

Jika riwayat atau rekomendasi belum tersedia, sembunyikan bagian yang kosong.
Tawarkan **Cari lagu** dan **Buka file** pada pemakaian pertama. Saat offline,
pertahankan akses ke audio lokal dan tampilkan pilihan untuk mencoba lagi.
Jangan mengisi aplikasi dengan lagu contoh dari rancangan.

## Warna dan teks

Merah utama dan warna kanvas mengikuti [ikon Blood 0.0.25](https://github.com/anomalyco/blood/blob/v0.0.25/site/public/favicon.svg).
Gunakan variabel dalam koleksi `BloodWave` di FigCraft.

| Variabel | Nilai | Penggunaan |
| --- | --- | --- |
| Merah Blood | `#DC1F3A` | Logo, tombol utama, filter terpilih, progres ponsel |
| Merah ikon | `#FF2436` | Ikon aksen, penanda mode aktif, progres pemutar mini desktop |
| Aksen terang | `#FF7184` | Teks aktif dan tautan pada latar gelap |
| Kanvas | `#0E0E0E` | Latar dasar |
| Bilah | `#19181A` | Navigasi samping dan pemutar mini desktop |
| Permukaan | `#222124` | Panel dan filter biasa |
| Kontrol | `#302D31` | Kolom pencarian dan kontrol sekunder |
| Teks utama | `#FAF8F8` | Judul, isi, ikon pada tombol merah |
| Teks sekunder | `#BDB9BC` | Artis, durasi, keterangan |

Gunakan Inter atau font sistem dengan ukuran visual sepadan. Ukuran dan tinggi
baris acuan: judul halaman 34/38 tebal, judul bagian desktop 26/30 tebal,
ponsel 23/30 tebal, judul lagu 16/20 semitebal, metadata 14/18 reguler.
Ikuti skala teks sistem. Saat ruang sempit, prioritaskan judul dan kontrol
putar. Beri label aksesibilitas untuk ikon, tanda fokus untuk keyboard, dan
area sentuh minimal 48 × 48 satuan logis. Hormati preferensi pengurangan gerak.

## Tata letak responsif

Ukuran berikut adalah contoh frame dalam satuan logis. Pilih tata letak dari
lebar konten yang tersisa setelah navigasi, antrean, dan area aman sistem.

| Layar | Navigasi | Margin konten | Kolom pilihan cepat terlihat |
| --- | --- | --- | --- |
| 1440 × 832 | Sidebar 248 | 32 | 3, atau 2 saat antrean terbuka |
| 1200 × 832 | Sidebar 248 | 32 | 2 |
| 768 × 832 | Rel ikon 72 | 24 | 2 |
| 412 × 892 dan 460 × 932 | Tab bawah | 20 | 1 |
| 320 × 848 | Tab bawah | 16 | 1 |

Sesuaikan status bar, tombol jendela, area aman, dan navigasi dengan sistem
operasi. Terapkan acuan ini saat mengubah [desktop](src/desktop/view.blood),
[Android](platforms/android/PlayerActivity.java), atau [iOS](platforms/ios/main.m).
