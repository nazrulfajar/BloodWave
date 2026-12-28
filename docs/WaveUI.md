# WaveUI di BloodWave

WaveUI adalah kumpulan komponen internal di atas `pkg/ui` Blood 0.0.25. Desktop
memakai Beranda, kartu, baris lagu, kontrol pemutar, dan sakelar bersama. Android
dan iOS masih menampilkan Views dan UIKit. Keduanya belum menjalankan layar Blood.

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
- Paket mobile mengikutsertakan `src/waveui/layout` beserta tesnya. CI
  menjalankan tes paket di runner sebelum kompilasi silang. Ini belum menguji
  rendering di perangkat.
- Untuk menghubungkan tampilan mobile, uji satu baris dengan
  [BloodView di Android](https://github.com/anomalyco/blood/blob/v0.0.25/pkg/ui/android/README.md)
  dan [Surface di iOS](https://github.com/anomalyco/blood/blob/v0.0.25/pkg/ui/ios/surface.blood).
  Validasi lifecycle, sentuhan, fokus, skala teks, pembaca layar dan perubahan
  ukuran sebelum mengganti layar native. Pertahankan pemutar dan pemilih
  berkas milik sistem selama migrasi.
