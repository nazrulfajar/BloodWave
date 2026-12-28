# WaveUI di BloodWave

WaveUI adalah kumpulan komponen internal di atas `pkg/ui` Blood 0.0.25. Desktop
memakai Beranda, kartu, baris lagu, kontrol pemutar, dan sakelar bersama. Pada layar
pemutar penuh Android dan iOS, kontrol transport yang sama dirender oleh Blood
melalui Vulkan dan Metal. Beranda dan layar mobile lain masih memakai Views dan UIKit.

## Menambah komponen

| Lokasi | Tanggung jawab |
| --- | --- |
| `src/waveui/foundation/` | Palet dan `DesignStyles`. Buat `bw_styles(mut v)` sekali pada setiap `draw`. `StyleId` hanya berlaku untuk frame itu. |
| `src/waveui/layout/` | Hitung lebar kolom dan batas baris. Modul `bloodwave.layout` murni, tanpa dependensi `ui`. |
| `src/waveui/components/` | Ikon, tombol ikon, tautan, filter dan sakelar. Komponen menerima `ui.View<M>` dan pesan dari pemanggil. |
| `src/ui/components/` | Komponen musik dengan `bloodwave.track.Track` dan `Msg`. |
| `src/ui/screens/` | Susunan komponen. `bw_home` menerima data antrean, indeks aktif, suasana dan lebar konten. |
| `src/ui/messages.blood` | Pesan dan tujuan navigasi. Host menangani efek samping seperti membuka berkas dan memulai audio. |

Folder WaveUI dan UI aplikasi masih berada di paket `bloodwave`. Komponen
bersama tidak boleh membaca `State` desktop, handle audio, jaringan, atau
ukuran platform. Tambahkan tes `*_tests.blood` di sebelah kode yang diuji.

Contoh pemanggilan dari dalam `draw`, dengan `st` milik frame saat ini:

```blood
bw_quick_row(mut v, st, ix, track, ix == current)
bw_player_controls(mut v, st, playing, loading, compact)
```

`ix` merujuk ke antrean yang sedang ditampilkan. Bungkus setiap daftar
dalam kontainer berkunci berbeda agar ID baris tidak bertabrakan.
`TrackPicked(ix)` dan `TrackMenu(ix)` memakai dua target terpisah. Jika
antrean berubah secara asinkron, host harus menolak kejadian dari daftar
lama atau memetakan identitas lagu sebelum menerapkan aksi.

## Lebar dan input

Host menghitung lebar bersih dalam satuan logis sesudah navigasi, margin,
area aman dan panel antrean. Desktop membaca `v.width()` agar perubahan
ukuran jendela memicu penyusunan ulang. Pada lebar bersih 1128, 776 dan 372,
Pilihan cepat masing-masing memiliki 3, 2 dan 1 kolom. Tiap kolom memuat
maksimal tiga lagu. Filter berpindah baris saat ruang habis karena gulir
horizontal belum tersedia di semua host. Kontrol ringkas menyisakan tombol
sebelumnya, putar/jeda, dan berikutnya. Shell desktop masih memakai sidebar
tetap dan kontrol lengkap.

## Verifikasi dan integrasi mobile

- CI Linux menyalin `src/waveui`, `src/ui` dan `track.blood` ke paket uji
  `scripts/ci/waveui/package.blood`. `blood test` di paket ini mendeteksi
  ketergantungan ke desktop. `ui.FakeShell` menguji aksi menu dan lagu tanpa GPU.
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
  `bw_player_controls`. Lebar di bawah 304 satuan logis memakai mode ringkas.
  MediaPlayer dan AVPlayer tetap memiliki sesi audio. Event 265 dengan
  `a=0/1` memberi tahu Blood kapan ikon putar/jeda harus berubah.
- Khusus strip ini, tanpa editor teks, bit 16–23 jawaban event memuat satu aksi
  (1 sebelumnya, 2 mundur 10 detik, 3 putar/jeda, 4 maju 10 detik, 5 berikutnya).
  Host memberi tanda bit 24 setelah presentasi frame tanpa drop. Patch di
  `scripts/ci/waveui/` menghapus bit tambahan sebelum host memproses
  keyboard. Jangan gunakan protokol ini untuk kolom teks.
- Tes headless memeriksa kelima aksi. Tes emulator Android dan simulator iOS
  membuka pemutar dan mewajibkan frame WaveUI serta kemajuan audio. Tes itu
  belum mengukur latensi sentuhan atau performa perangkat fisik.
