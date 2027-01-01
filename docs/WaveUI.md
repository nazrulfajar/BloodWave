# WaveUI di BloodWave

WaveUI adalah kumpulan komponen internal di atas `pkg/ui` Blood 0.0.25. Desktop
memakai Beranda, kartu, baris lagu, kontrol pemutar, navigasi, pencarian, dan
sakelar bersama. Pada layar pemutar penuh Android dan iOS, kontrol transport yang
sama dirender oleh Blood melalui Vulkan dan Metal. Beranda dan layar mobile lain
masih memakai Views dan UIKit.

Semua komponen mengikuti [DESIGN.md](../DESIGN.md) dan halaman `03 / Komponen`
pada [BloodWave.figcraft](design/BloodWave.figcraft): warna, tipografi, margin,
padding, radius, tinggi baris, dan area sentuh 48 × 48.

## Fondasi desain

| Lokasi | Tanggung jawab |
| --- | --- |
| `src/waveui/foundation/theme.blood` | Palet warna dan `DesignStyles`. Buat `bw_styles(mut v)` sekali pada setiap `draw`. `StyleId` hanya berlaku untuk frame itu. |
| `src/waveui/foundation/tokens.blood` | Token jarak (`BW_S*`), radius (`BW_R_*`), ukuran kontrol (`BW_TOUCH`, `BW_SWITCH_*`, `BW_CHIP_*`, `BW_ROW_*`), `bw_cover_radius(size)`, dan `bw_margin_for(width)`. |
| `src/waveui/layout/grid.blood` | Hitung lebar kolom dan batas baris. Modul `bloodwave.layout` murni, tanpa dependensi `ui`. |
| `src/waveui/layout/responsive.blood` | `metrics(window_width, queue_open)` memilih mode shell (Sidebar 248 / Rail 72 / BottomTabs), margin 32 / 24 / 20 / 16, lebar konten, jumlah kolom cepat dan kartu. |
| `src/waveui/components/` | Komponen generik `ui.View<M>`: navigasi, tombol, filter, input, sakelar, baris, kartu, pemutar, pencarian, dekorasi, dan permukaan. Ikon ada di `icons.blood` dan `icon_glyphs.blood`. |
| `docs/design/icons/` | Ekspor SVG ikon dari halaman FigCraft; sumber `scripts/design/build_waveui_icons.mjs`. |
| `src/ui/components/` | Komponen musik dengan `bloodwave.track.Track` dan `Msg`: sampul, kartu lagu, baris lagu, kontrol pemutar, kolom pencarian, empty state. |
| `src/ui/screens/` | Susunan komponen. `bw_home` menerima data antrean, indeks aktif, suasana dan lebar konten. `bw_kit_showcase` menampilkan katalog komponen untuk desktop dan mobile. |
| `src/ui/messages.blood` | Pesan dan tujuan navigasi. Host menangani efek samping seperti membuka berkas dan memulai audio. |

Folder WaveUI dan UI aplikasi masih berada di paket `bloodwave`. Komponen
bersama tidak boleh membaca `State` desktop, handle audio, jaringan, atau
ukuran platform. Tambahkan tes `*_tests.blood` di sebelah kode yang diuji.

Contoh pemanggilan dari dalam `draw`, dengan `st` milik frame saat ini:

```blood
bw_quick_row(mut v, st, ix, track, ix == current)
bw_player_controls(mut v, st, BwTransport { playing, loading }, 272.0, false)
bw_filter_chip(mut v, "mood0", "Semua", 86.0, selected, .None, st, Msg.MoodPicked("Semua"))
```

`ix` merujuk ke antrean yang sedang ditampilkan. Bungkus setiap daftar
dalam kontainer berkunci berbeda agar ID baris tidak bertabrakan.
`TrackPicked(ix)` dan `TrackMenu(ix)` memakai dua target terpisah. Jika
antrean berubah secara asinkron, host harus menolak kejadian dari daftar
lama atau memetakan identitas lagu sebelum menerapkan aksi.

## Ikon

Ikon WaveUI memakai bounds vektor FigCraft (lebar dan tinggi node tanpa padding
stroke). `bw_icon` menggambar pada ukuran alami, `bw_icon_sized` menskalakan
path ke lebar dan tinggi yang diberikan, dan `bw_icon_center` memusatkannya di
kotak tetap. Warna selalu berasal dari argumen `ink`.

| Enum `BwIcon` | Sumber FigCraft | Bounds | Catatan |
| --- | --- | --- | --- |
| `Search`, `Home`, `HomeOff`, `Library`, `Queue` | Cari, Beranda, Pustaka, Antrean | 18.1×17.9, 18×18.5, 18×18.5, 16×19, 19.5×14 | `Home` terisi, `HomeOff` garis |
| `Sunset`, `Headphones`, `Moon`, `Mic` | Senja, Fokus, Jazz, Indie | 20×17, 18×18, 16.939×17.762, 14×19 | Ikon suasana |
| `Prev`, `Next`, `Play`, `Pause`, `Rewind`, `Forward` | Sebelumnya, Berikutnya, Putar, Jeda, Mundur, Maju | 16×16, 16×16, 15×19, 14×18, 18.46×19.09, 18.46×19.09 | `Stop` bukan dari FigCraft |
| `Lyrics`, `ChevronUp`, `ChevronDown`, `ChevronLeft`, `ChevronRight`, `ChevronSmall` | Lirik, Naik, Turun, Kembali, Lanjut, Buka | 20×19, 14×7, 14×7, 7×14, 7×14, 5×10 | `ChevronSmall` garis 2.3 |
| `Close`, `Heart`, `Device`, `File`, `Playlist`, `Recent`, `Settings`, `Artist`, `Album`, `Chart` | Tutup, Lagu Disukai, Lagu di Perangkat, File, Playlist, Baru Diputar, Pengaturan, Artis, Album, Rekap | 14×14, 20×17.75, 14×20, 20×16, 18×17, 18×18, 18.8×20.4, 16×18, 20×20, 18×16 | `Heart` terisi dan bergaris |
| `Repeat`, `Speaker`, `SoundWaves` | Ulangi, Speaker, Gelombang suara | 18×18, 11×16.667, 5.925×13.6 | Pemutar dan volume |
| `Shuffle`, `Note`, `Fade`, `Theme`, `Text`, `Wifi` | Acak, Nada, Pudar, Tema, Teks, Wi-Fi | 18×18, 18×20, 18×10, 17.768×17.971, 17×13, 16×9 | Preferensi dan aksi musik |
| `Dots`, `Podcast` | — | 4×18, 20×20 | Digambar langsung di `icons.blood` |

Pemetaan preferensi FigCraft: Putar otomatis `Play`, Samakan volume `Note`,
Transisi lagu `Fade`, Tema `Theme`, Lirik besar `Text`, Simpan riwayat
`Recent`, Rekap tahunan `Chart`. Tombol Buka file memakai `File`; aksi Acak
memakai `Shuffle`; daftar tujuan memakai `ChevronSmall` untuk chevron 5×10.

Ubah SVG di `docs/design/icons/` (hasil ekspor FigCraft) lalu jalankan:

```sh
node scripts/design/build_waveui_icons.mjs
```

Skrip itu membangkitkan `src/waveui/components/icon_glyphs.blood` (path stroke
dan triangulasi untuk ikon terisi) serta `platforms/android/GlyphPaths.java`
untuk `GlyphView`. Jangan menyunting kedua berkas hasil bangkitan secara manual.

## Katalog komponen

### Navigasi

| Fungsi | Acuan FigCraft | Ukuran dan perilaku |
| --- | --- | --- |
| `bw_brand_full`, `bw_brand_symbol` | Merek | 190 × 36 atau 36 × 36; enam batang 4 px radius 2, tinggi 10/21/33/18/27/12. |
| `bw_sidebar_item` | Tujuan Sidebar | 220 × 48, radius 13, latar aktif `bw_nav_on_bg()`, indikator 3 × 20, ikon di x19, label x53 (16/600 aktif, 16/500 biasa). |
| `bw_rail_item` | Tujuan Rail | 48 × 48, radius 13, indikator kiri, ikon tengah. |
| `bw_collection_menu_item` | Menu koleksi | 220 × 48, radius 13, ikon aksen dan label 16/500. |
| `bw_queue_session` | Antrean sesi | 220 × 48, badge hitung 24 px, latar aktif saat panel terbuka. |
| `bw_library_destination` | Tujuan Pustaka | 522 × 64 (desktop) atau 372 × 72 (mobile), ikon aksen, detail kanan, chevron 5 × 10, garis bawah dari x54. |
| `bw_tab_item`, `bw_mobile_tab_bar` | Tujuan Tab / Bilah tab | 56 tinggi radius 28; bar 66 tinggi radius 33, padding 5, tiga tab sama lebar. |
| `bw_safe_area_top` | Area aman | 56 tinggi dengan dynamic island untuk 412/460; 34 tinggi untuk 320. |

### Tombol dan aksi

| Fungsi | Acuan FigCraft | Catatan |
| --- | --- | --- |
| `bw_button` | Tombol | 48 tinggi, radius 24; `Primary` merah 16/600, `Secondary` kontrol + border 16/500; ikon opsional 20 px. |
| `bw_play_button` | Putar dan jeda | Lingkaran merah 48/68/70; ikon Putar 15 × 19, Jeda 14 × 18, Stop 14 × 14. |
| `bw_circle_button` | Tombol bulat | Hit 48 × 48, lingkaran 46 × 46; aktif merah. |
| `bw_icon_button` | Tombol ikon | Area sentuh minimal 48 × 48, ikon di tengah. |
| `bw_link_action` | Buka antrean | Tautan aksen 15/500 + chevron 7 × 14, lebar 122. |
| `bw_music_action` | Aksi musik | Pill 48 tinggi radius 24, ikon + label 16/600 di tengah. |
| `bw_collection_action` | Tindakan koleksi | Baris 252 × 54, ikon aksen, label 17/500, pemisah dari x55. |
| `bw_artist_link` | Tautan artis | Nama aksen 20/600 (desktop) atau 18/600 (mobile) + chevron. |
| `bw_player_controls`, `bw_mode_button` | Kontrol pemutar | Acak, Sebelumnya, Putar/Jeda, Berikutnya, Ulangi. Tombol tengah 48 px putih di desktop, 70 px merah di ponsel. Mode aktif memakai ikon dan titik #FF2436. Ulangi satu menambahkan angka 1. |
| `bw_seek_bar`, `bw_volume` | Bilah desktop | Progres di tepi atas. Klik atau seret untuk mengatur posisi dan volume. Tombol speaker membisukan suara. Volume 160 × 48, atau 128 × 48 pada rel. |

### Input, filter, sakelar, preferensi

| Fungsi | Acuan FigCraft | Catatan |
| --- | --- | --- |
| `bw_search_field` | Pencarian | 48 tinggi radius 24, ikon cari di kiri, border fokus 2 px, tombol hapus 48 × 48 saat terisi. |
| `bw_filter_chip` | Filter suasana | Hit 48, pill 40 radius 11; terpilih merah, biasa permukaan + border; ikon aksen saat biasa dan putih saat terpilih. |
| `bw_search_tab` | Filter pencarian | Teks 14/17 px, aktif 700 aksen, garis bawah 3 px radius 1.5 dengan panjang mengikuti lebar teks FigCraft untuk kategori bawaan. |
| `bw_switch`, `bw_switch_row` | Sakelar | Hit 60 × 48, trek 54 × 32 radius 16, kenop 26 px inset 3. |
| `bw_preference_row` | Preferensi | Baris 60 tinggi, ikon aksen 24 px, label 17/500 di x54, detail kanan 15/500, sakelar opsional, pemisah dari x54. |
| `bw_section_header`, `bw_page_heading`, `bw_section_divider` | Beranda / Panduan | Judul halaman 34/38; judul bagian 26/30 (desktop) atau 23/30 (mobile); aksi tautan kanan. |
| `bw_message_state` | Layar adaptif | Keadaan kosong/offline/gagal: judul 24/600, detail 16/400, aksi sekunder opsional 130 × 48. |

### Baris, kartu, dan pencarian

| Fungsi | Acuan FigCraft | Catatan |
| --- | --- | --- |
| `bw_cover`, `bw_cover_art`, `bw_cover_meta` | Sampul / Keterangan sampul | `bw_cover_art` menampilkan `ui.ImageId` yang sudah diunggah di dalam kotak radius dan clip yang sama; jika tidak ada gambar, placeholder memakai inisial grafem pertama. Varian `bw_track_card_art`, `bw_track_row_art`, `bw_quick_row_art`, `bw_queue_row_art`, dan `bw_music_list_row_art` meneruskan gambar ke barisnya; varian lama tetap memakai placeholder. Kartu lebar memakai judul 16/600 + detail 14/400, kartu ringkas (< 190) memakai judul 14/600 setinggi 17 dengan jarak 7. |
| `bw_track_card` | Keterangan sampul | Sampul selebar kartu, teks aktif beraksen. |
| `bw_quick_row` | Lagu pilihan cepat | 60 tinggi, sampul 48 radius 12, jarak 14, judul 16/600, detail 14/400; target `hit` dan `menuhit` terpisah. |
| `bw_track_row`, `bw_queue_row` | Baris lagu | 68 / 74 tinggi, nomor 28, sampul 48 radius 12, garis bawah dari x88. |
| `bw_music_list_row` | Daftar musik | `BwListRowKind.Song` (judul x89, sampul 48) atau `.Album` (judul x38); status aktif menampilkan gelombang merah. |
| `bw_top_result_row` | Baris hasil teratas | 68 tinggi untuk 372, 80 tinggi untuk 360/416; sampul 48/56 radius 12, tautan opsional. |
| `bw_result_identity` | Identitas hasil | 252 (19/600 + 16/400) atau 176/172 (16/600 + 14/400). |
| `bw_account_result_row` | Akun hasil pencarian | 372 × 81 atau 776/1128 × 91, avatar 48/60, nama dan akun, jumlah di kanan. |
| `bw_profile_media` | Sampul dan profil pencarian | `Cover` radius 16 atau `Artist` lingkaran. |
| `bw_empty` | Empty state | Dua aksi 132 × 48: Cari lagu dan Buka file. |

### Pemutar dan dekorasi

| Fungsi | Acuan FigCraft | Catatan |
| --- | --- | --- |
| `bw_now_playing_identity` | Identitas lagu | 60 tinggi; lebar 20/600 + 14/400, ringkas 16/600 + 14/400. |
| `bw_play_status` | Status lagu | 91 × 24; lima batang merah + `Diputar` aksen, atau dua batang jeda + `Dijeda`. |
| `bw_queue_toggle` | Panel antrean | 140 × 48, ikon antrean dan chevron naik/turun. |
| `bw_lyrics_chip` | Lirik di bilah | 96 × 48 radius 24; aktif memakai latar putih 5% dan aksen. |
| `bw_music_nav_button` | Navigasi musik | 48 × 48, lingkaran 46 × 46. |
| `bw_progress_bar` | Pemutar mini | Track putih 14.5%, isi merah, radius 2 (2.5 tinggi). |
| `bw_mini_player` | Pemutar mini | 64 tinggi radius 20, sampul 48, area buka pemutar selebar `width - 150`; tombol sebelumnya / putar-jeda / berikutnya 48 × 48 di x `width - 150`, `width - 102`, `width - 54`. |
| `bw_mood_tile`, `bw_mood_list_row` | Suasana · Desktop / Daftar | Kartu radius 18 atau baris 55/60/52 tinggi dengan 15 batang gelombang sesuai suasana. |
| `bw_sound_wave`, `bw_active_cover_indicator`, `bw_liked_cover` | Arus suara / Indikator sampul aktif / Sampul Lagu Disukai | Dekorasi kanvas; indikator 38 × 38, sampul suka 146 × 146. |
| `bw_recap_cover`, `bw_recap_illustration`, `bw_swatch` | Sampul rekap / Ilustrasi Rekap / Contoh warna | Sampul radius 22 `bw_recap_bg()`; ilustrasi 572 × 425 atau 412 × 278; swatch 166 × 138. |

## Sampul dan artwork

Sampul nyata diambil dari thumbnail YouTube Music yang stabil berdasarkan video
id: `https://i.ytimg.com/vi/<id>/maxresdefault.jpg` lalu jatuh ke
`mqdefault.jpg`. `src/core/track.blood` memvalidasi id (1–64 karakter ASCII
`[A-Za-z0-9_-]`) dan menyusun URL; URL lain ditolak sehingga tidak ada
permintaan ke host sembarang. Thumbnail dipotong persegi di tengah dan
diperkecil menjadi 320 × 320 piksel sebelum ditampilkan; sampai gambar siap,
komponen memakai placeholder inisial.

- **Desktop** (`src/desktop/artwork.blood`): antrean prefetch untuk trek yang
  sedang terlihat (antrean, riwayat, pencarian, pustaka; maksimum 48 entri
  cache), unduhan berbatas 1,5 MiB dengan timeout, decode `pkg/image`, cache
  LRU di memori, dan unggah texture lewat handle jendela saat pesan diproses.
  `Msg.ArtKick` memulai pemuatan saat aplikasi dibuka; `Msg.ArtTick` mengambil
  satu sampul per giliran agar UI tetap menggambar di antaranya. Entri yang
  digusur dilepas kembali dengan `release_image`.
- **Android** (`platforms/android/Artwork.java`): `LruCache` 18 MiB (maksimum
  48 bitmap), cache disk di `cacheDir/artwork` (maksimum 1,5 MiB per file,
  dipangkas ke 120 file saat melewati 160), decode dengan sampel dan crop
  tengah persegi, digambar oleh `CoverDrawable` dengan sudut membulat. Semua
  `bindCover` dan baris hasil pencarian memakai loader ini; file lokal tetap
  memakai inisial.
- **iOS** (`platforms/ios/main.m`): `NSCache` 48 gambar/18 MiB, cache disk di
  `Caches/artwork` dengan pemangkasan yang sama, `NSURLSession` dengan timeout
  8 detik dan batas 1,5 MiB, decode/crop 320 px persegi, serta daftar penunggu
  per video id agar beberapa tampilan (mini player, pemutar, antrean, lirik)
  berbagi satu unduhan.

## Layar katalog

`bw_kit_showcase(mut v, st, width)` di `src/ui/screens/kit.blood` merangkai
seluruh komponen di atas dalam delapan bagian: navigasi, aksi, input, baris,
pencarian, pemutar, suasana, dan dekorasi. `width` adalah lebar tata letak yang
tersedia untuk layar katalog (diuji pada 288, 320, 412, 768, dan 1440); pada
lebar < 480 tampilan memakai varian mobile (brand simbol, safe area, tab bar,
mini player 296/380 atau selebar yang tersedia, kartu 136); pada lebar ≥ 480
memakai varian desktop. Gunakan layar ini sebagai contoh pemakaian dan sebagai
uji asap saat menambah komponen baru.

## Lebar dan input

Host menghitung lebar bersih dalam satuan logis sesudah navigasi, margin,
area aman dan panel antrean. `bloodwave.layout.metrics(window_width, queue_open)`
mengikuti tabel DESIGN.md: 1440 → sidebar 248, margin 32, tiga kolom cepat
(dua saat antrean terbuka); 1200 → sidebar 248, margin 32, dua kolom; 768 →
rel ikon 72, margin 24, dua kolom; 412/460 → tab bawah, margin 20, satu kolom;
320 → tab bawah, margin 16, satu kolom. Desktop membaca `v.width()` agar
perubahan ukuran jendela memicu penyusunan ulang. Filter berpindah baris saat
ruang habis karena gulir horizontal belum tersedia di semua host. Kontrol
ringkas menyisakan tombol sebelumnya, putar/jeda, dan berikutnya. Shell desktop
memakai sidebar tetap dan kontrol lengkap.

## Verifikasi dan integrasi mobile

- CI Linux menyalin `src/waveui`, `src/ui` dan `track.blood` ke paket uji
  `scripts/ci/waveui/package.blood`. `blood test` di paket ini mendeteksi
  ketergantungan ke desktop. `ui.FakeShell` menguji aksi menu dan lagu tanpa GPU.
- Tes UI berbasis `ui.Scene` membutuhkan eksekusi native (Clang + SDK) saat
  dijalankan lokal; di lingkungan tanpa Clang, `blood test --engine vm` tetap
  menjalankan seluruh tes murni dan `blood check` memverifikasi tipe seluruh
  tes scene. Di CI, seluruh tes scene (termasuk `kit_tests.blood`) ikut dijalankan.
- Integrasi saat ini: `src/desktop/chrome.blood` memakai brand, item sidebar,
  antrean sesi, kolom pencarian, tombol, kontrol lirik/antrean, dan kontrol
  transport bersama; `src/desktop/screens.blood` memakai tab pencarian yang
  membungkus baris saat ruang habis. Daftar tujuan Pustaka di
  `src/desktop/library_host.blood` memakai `bw_library_destination`, dan semua
  sampul desktop (Beranda, Pencarian, Antrean, detail, lirik, pemutar) memakai
  varian `*_art`. Markup lama di `details.blood`, `library_host.blood`, dan layar
  native mobile tetap dipertahankan; jangan menambah gaya baru di sana tanpa
  memetakannya ke token di atas.
- Kontrak kunci yang dipakai tes dan host: baris memakai `entry_id` atau
  `index` sebagai kunci; target sentuh terpisah memakai `hit` dan `menuhit`;
  mini player memakai `hit`, `prevwrap.prev`, `playwrap.play`,
  `nextwrap.next`; kontrol transport memakai `controls` dengan anak
  `shuffle`/`prev`/`play`/`next`/`repeat`; tab mobile memakai
  `home`/`search`/`library`; kolom pencarian memakai `input` di dalam
  kunci field yang diberikan pemanggil. `bw_brand_logo` kini merender logo
  lengkap beserta teks "BloodWave"; jangan menambah label kedua di sebelahnya.
- `DesignStyles` memetakan sampul sebagai berikut: `cover_xs`/`cover_sm` = 12,
  `cover_md`/`cover_lg`/`cover_card` = 16, `cover_hero` = 22. Gunakan
  `bw_cover_radius(size)` untuk komponen baru. Beberapa warna lokal yang belum
  menjadi token tema: kenop putih `#FFFFFF`, garis progres putih 14.5%, latar
  chip lirik putih 5%, area aman `#000000`, gradien sampul suka, dan garis
  rekap `#FF788A`/`#FF7487`.
- CI menguji paket inti mobile lebih dahulu. Setelah itu `stage_ui_host` memeriksa
  SHA-256 arsip Blood yang dipin, menyalin host dan lisensi MIT, lalu memilih
  manifest dan ekspor di `platforms/mobile/waveui/` sesuai target. Build library
  menargetkan paket `bloodwave` agar ABI katalog dan ekspor UI sama-sama tersedia.
- Android memakai `BloodView` di dalam `WaveControls`. Registrasi JNI terjadi
  saat kontrol dibuat. iOS memasang `BloodSurface` dari `BloodViewController.m`
  sebagai anak pengendali pemutar. Kedua host mempertahankan kontrol native
  sampai renderer menerima frame pertama. Android memakai kontrol native saat
  eksplorasi sentuh aktif pada saat pembuatan kontrol.
- `src/ui/mobile/transport.blood` meneruskan status pemutaran ke
  `bw_player_controls`. Antrean satu lagu menyembunyikan Sebelumnya dan Berikutnya.
  MediaPlayer dan AVPlayer tetap memiliki sesi audio. Event 265 mengirim status
  lewat `a`: bit 0 diputar, bit 1 acak, bit 2–3 ulangi (0 mati, 1 semua, 2 satu),
  dan bit 4 antrean satu lagu.
- Khusus strip ini, tanpa editor teks, bit 16–23 jawaban event memuat satu aksi
  (1 sebelumnya, 2 acak, 3 putar/jeda, 4 ulangi, 5 berikutnya).
  Host memberi tanda bit 24 setelah presentasi frame tanpa drop. Patch di
  `scripts/ci/waveui/` menghapus bit tambahan sebelum host memproses
  keyboard. Jangan gunakan protokol ini untuk kolom teks.
- Tes headless memeriksa kelima aksi. Tes emulator Android dan simulator iOS
  membuka pemutar dan mewajibkan frame WaveUI serta kemajuan audio. Tes itu
  belum mengukur latensi sentuh atau performa perangkat fisik.
