# BloodWave — rencana implementasi fitur YouTube Music

**Mandat agen:** buat pengguna bisa mencari, memutar, menemukan kembali, mengelola, dan membagikan musik serta podcast di Windows, Linux, macOS, Android, dan iOS. Pertahankan pemutar lokal dan kualitas audio BloodWave. Gunakan satu rencana ini sebagai daftar kerja dan catatan serah terima.

**Acuan arsitektur, 28 Desember 2026:** `966a338` pada `feat/figcraft-ui` mencakup WaveUI dan perbaikan kontrol pemutar mobile. Inspeksi ini membaca kode dan skrip build. Hasil CI untuk `7d76a4a` dan `29cb2e0` belum memverifikasi integrasi ini. Cocokkan `git status --short`, `git rev-parse HEAD` dan [panduan WaveUI](WaveUI.md) sebelum mulai. Gunakan satu workspace utama BloodWave dan pertahankan perubahan pengguna.

**Urutan pertama: F00 → F01 → F02.** Rekam baseline WaveUI, samakan kontrak data dan pisahkan pencarian dari pemutaran. Putar A, cari B, buka menu B, pilih **Putar berikutnya**. A harus terus berjalan sampai selesai atau pengguna memilih B. Ulangi saat A masih dimuat dan ketika pencarian kosong, terlambat atau gagal. Gunakan dua sumber uji yang dapat diputar tanpa layanan live.

**Keputusan implementasi:** pertahankan arsitektur hibrida. Bagikan aturan katalog dan antrean melalui Blood. Pakai WaveUI di area yang sudah didukung, lalu integrasikan fitur pada Views dan UIKit untuk layar mobile lainnya. Ekspansi renderer ke seluruh layar mobile memerlukan bukti dukungan input, aksesibilitas dan lifecycle tersendiri; pekerjaan katalog bisa berjalan tanpa migrasi tersebut.

## 1. Aturan eksekusi

1. Ambil ID paling awal yang dependensinya siap. Setiap ID boleh dipecah menjadi beberapa PR kecil: kontrak dan tes → perilaku → integrasi host → bukti. Selesaikan satu alur pengguna sebelum memperluas alur berikutnya. Pertahankan build kelima target di setiap PR.
2. Untuk setiap fitur, catat **sumber × platform × akun/wilayah** yang berlaku. Gunakan `lokal` untuk fungsi BloodWave, `resmi` untuk integrasi yang terbukti didukung, `eksternal` untuk membuka tujuan resmi, `terblokir` untuk bagian yang memerlukan akses atau hak tambahan, dan `tidak berlaku` dengan alasan. Satu fitur dapat memiliki beberapa status.
3. Fitur lokal harus berfungsi tanpa sign-in. Validasi operasi online satu per satu terhadap dokumentasi, izin, respons, kuota, dan akun uji. Akses Data API YouTube tidak menjamin akses pustaka, rekomendasi, stream, atau hak Premium YouTube Music. Pisahkan identitas dan label kedua layanan.
4. Bila integrasi tertutup, sediakan tindakan spesifik seperti **Buka di YouTube Music** jika ada tautan valid. Jika tidak ada tujuan yang sesuai, jelaskan keterbatasan di tempat yang relevan. Catat bukti dan prasyarat pembuka blokir, lalu lanjutkan pekerjaan independen. Tautan, respons tiruan, dan padanan lokal tidak membuktikan paritas resmi.
5. Centang ID setelah kriteria **Lulus** dan pemeriksaan §5 terpenuhi. Untuk ID campuran, laporkan subfitur yang selesai dan biarkan ID terbuka selama masih ada cakupan yang tertunda. Dependensi berikutnya boleh memakai bagian yang sudah terbukti. Perbarui §6 dalam dokumen ini setelah setiap sesi.

## 2. Peta kode dan keputusan teknis

### 2.1 Batas modul di workspace

| Kode yang menjadi acuan | Tanggung jawab dan batas perubahan |
|---|---|
| `src/core/{track,queue,lrc}.blood` | Model `Track`, aturan `Player`, parsing durasi dan LRC. Simpan aturan antrean dan transformasi data di sini tanpa UI, jaringan, GPU atau perangkat audio. Desktop memakai `Player`; mobile saat ini hanya memakai sebagian aturan melalui `bw_next`. |
| `src/stream/`, `src/audio/`, `native/` | Parser katalog `ytmusic.blood` dan resolusi `resolve.blood` ikut masuk paket mobile. Desktop memakai `search_http.blood`, `http.blood`, pipeline WebM/Opus, HLS/TS/AAC, WAV/FLAC dan sink PCM native. Isolasi koneksi lama yang tidak resmi; jangan kirim kredensial melalui jalur ini. Pertahankan CLI dan sink uji. |
| [WaveUI](../src/waveui/foundation/theme.blood) | `foundation/theme.blood` menyediakan `DesignStyles`; buat `bw_styles(mut v)` per frame, jangan simpan `StyleId`. `layout/grid.blood` murni, sedangkan `components/` memuat ikon, aksi, filter dan sakelar generik. Ikon bersama berada di `src/waveui/components/icons.blood`. |
| [UI aplikasi](../src/ui/messages.blood) | `messages.blood` mendefinisikan `Page` dan `Msg`. `components/` berisi sampul, kartu, baris, keadaan kosong dan kontrol pemutar. [screens/home.blood](../src/ui/screens/home.blood) menyusun `bw_home`; [mobile/transport.blood](../src/ui/mobile/transport.blood) merender tombol pada pemutar mobile. Berikan data tampilan dan pesan sebagai parameter. Jaga paket ini bebas dari `State` desktop, HTTP dan handle audio. |
| `src/desktop/` | `view.blood` memiliki `State` dan `draw`, `chrome.blood` mengatur shell dan memanggil `bw_home`, `screens.blood` masih memuat Cari, Pustaka dan detail. `events.blood` mengeksekusi `Msg`; `playback.blood` mengatur perangkat, pemuatan dan tick. Pindahkan komposisi layar ke `src/ui/` hanya saat datanya sudah terpisah dari host. |
| `src/mobile/{bridge,mobile}.blood` | ABI katalog UTF-8: `bw_mobile` operasi 1/2 untuk request/hasil pencarian dan 3/4 untuk request/hasil player. `bw_next` menerima repeat-all, `bw_active_line` memakai lirik demo. Pertahankan pemanggil lama; buat jalur berversi untuk perintah antrean dan lirik sebenarnya. |
| `platforms/android/` | `PlayerActivity.java` mengelola Views, `SongRows`, daftar `queue`, worker dan MediaPlayer. `Catalog.java` memakai HTTPS sistem dan `bridge.c` untuk JNI. `UiKit.java` dan `GlyphView.java` tetap dipakai layar native. [WaveControls.java](../platforms/android/WaveControls.java) membungkus `BloodView` Vulkan di pemutar penuh. |
| `platforms/ios/` | `main.m` memuat `PlayerController`, `_songs`, UIKit, AVPlayer dan siklus scene. `Catalog.h` memakai NSURLSession. [WaveControls.m](../platforms/ios/WaveControls.m) memasang `BloodSurface` Metal sebagai child controller di pemutar penuh. Daftarkan implementasi dan framework tambahan di `scripts/ci/apple.sh`. |

### 2.2 Dua jalur komunikasi mobile

1. **Katalog dan antrean.** Host memanggil Blood untuk membentuk permintaan atau mengolah respons lalu menjalankan I/O dengan API sistem. Host saat ini menyimpan daftar aktif dan memanggil `Catalog.next`/`bw_next`. Migrasikan keputusan transisi ke fungsi murni `src/core/queue.blood` yang dipakai semua target. Satu pemilik sesi per host menyimpan hasil transisi dan mengeksekusi efek audio. Jangan membuat salinan sesi yang dapat berubah sendiri di komponen UI.
2. **Kontrol pemutar.** `WavePlayer` hanya menyimpan `playing` dan satu `action`. `wave_draw` → `bw_player_controls` → `wave_on` → `blood_android_event` atau `blood_ios_event` → `WaveControls` → aksi MediaPlayer/AVPlayer. Setelah host mengonfirmasi keadaan, event `265` dengan `a=0/1` memperbarui ikon. Pertahankan fallback native hingga frame pertama berhasil dan saat renderer tidak tersedia. Android juga memilih fallback bila eksplorasi sentuh aktif saat kontrol dibuat.

| Kontrak kontrol di `platforms/mobile/waveui/` | Implikasi untuk agen |
|---|---|
| Bit 16–23 menyampaikan satu aksi: `1` Previous, `2` −10 dtk, `3` Play/Pause, `4` +10 dtk, `5` Next. Bit 24 menandai frame yang berhasil ditampilkan. | Aksi dikonsumsi sekali. Patch `scripts/ci/waveui/{android,ios}_host.py` membersihkan bit tambahan sebelum pemrosesan input. Jangan pakai kanal ini untuk teks pencarian, metadata, seek absolut, lirik atau daftar. |
| Lebar kontrol `<304` satuan logis memakai tiga tombol; mulai `304` ada lima. `wave_draw` saat ini memasok `loading=false`. Ekspor `*_snapshot` mengembalikan `0`. | F04 menyimpan sesi di lapisan data. F13 harus memperluas kontrak secara eksplisit jika perlu menampilkan buffering atau kapabilitas tambahan. Untuk perubahan ABI, perbarui kedua host, shim Blood, patch terkait dan tes bersama. |

### 2.3 Kontrak data yang dituju

Nama berikut adalah usulan. Pertahankan Blood 0.0.25 dan kompatibilitas `Track` serta ABI yang sudah dirilis.

- `MediaRef(source, kind, id)` mengidentifikasi konten; `QueueEntry(entryId, mediaRef, origin)` mengidentifikasi satu kemunculan. Dua entri lagu sama tetap dapat dipindahkan dan dihapus sendiri. Gunakan ID stabil untuk artis, album, playlist, episode dan file; judul hanya untuk tampilan.
- `CatalogPage(items, cursor, source, fetchedAt)` dan `Section(title, items, more)` melayani pencarian dan jelajah. Simpan `query/filter`, posisi gulir dan `requestId` per layar. Batalkan permintaan lama; abaikan respons yang salah akun, generasi atau halaman. Batasi ukuran, kedalaman, jumlah halaman dan cursor berulang.
- `PlaybackSession` memiliki entri aktif, urutan asli/acak, riwayat langkah, repeat, posisi, sumber, generasi dan status `idle/loading/playing/paused/buffering/ended/error`. Blood menentukan transisi; host memiliki perangkat, thread, file, timer dan fokus audio. Mini-player, pemutar penuh dan kontrol OS membaca sesi yang sama.
- `Capabilities` ditentukan per operasi dan item: baca, tulis, putar dalam aplikasi, seek, video, latar belakang, offline, lirik, bagikan, cast. Tinjau ulang saat akun atau hak berubah. Bedakan `empty`, `offline`, `timeout`, `quota`, `authRequired`, `forbidden`, `unavailable`, `unsupported`, `invalidData` dan `cancelled`. Batasi retry otomatis pada pembacaan yang aman.
- Operasi baru lintas ABI memakai UTF-8 dengan versi, ID permintaan, payload atau kode kegagalan. Android dan iOS saat ini memeriksa batas 8 MiB untuk respons katalog sebelum transformasi dan menyediakan buffer keluaran 1 MiB. Uji batas dan hasil terlalu besar; gunakan paginasi, jangan potong JSON. Jangan lewatkan byte audio atau gambar melalui JSON.
- Pisahkan penyimpanan permanen per profil dari cache sementara. Simpan referensi media, posisi, antrean, pustaka, item playlist berurutan, preferensi, riwayat, progres episode dan pekerjaan tertunda. Token berada di penyimpanan aman OS. URL stream sementara, header dan cookie tidak masuk snapshot, log, laporan crash, fixture atau artefak.
- Ikuti [panduan desain](../DESIGN.md), [berkas FigCraft](design/BloodWave.figcraft) dan [pratinjau](design/BloodWave-Home.png). Pertahankan Beranda, Cari, Pustaka, aksen Blood, bilah pemutar dan antrean adaptif. Tambah akses Jelajah dan Podcast dari navigasi yang ada. Gunakan isi nyata, keadaan kosong, memuat, gagal, coba lagi dan offline. Tampilkan sumber data secara jelas.

## 3. Urutan implementasi dan kriteria penerimaan

### Milestone A — satu sesi yang dapat diandalkan

- [ ] **F00 · Baseline hibrida** — tanpa dependensi. Catat SHA dan daftar berkas lokal yang diperlukan oleh [tiga tahap build](#51-tiga-tahap-build-yang-harus-tetap-lolos). Periksa bahwa perubahan desktop, `src/ui`, `src/waveui`, kedua `WaveControls`, manifest, skrip, resource dan tes host tersedia bersama. Bila checkout hanya berisi HEAD lama, tandai baseline WaveUI belum tersedia di sana; jangan membuat implementasi pengganti. Bandingkan layar dengan §4 per platform, wilayah dan jenis akun. Catat selisih di §6.

  **Lulus:** ada reproduksi A/B per host serta bukti kontrol native, frame WaveUI dan progres audio pada revisi yang mencakup migrasi. Pisahkan bukti dari CI lama. Tandai pemeriksaan yang menunggu perangkat atau akun.

- [ ] **F01 · Model, identitas baris dan data lintas ABI** — F00. Terapkan §2.3 pada satu pencarian dan satu file lokal. Gunakan penyedia lokal, stub uji dan adapter online terpisah. Kerjakan tiga perubahan berikut sebelum memindahkan daftar:

  1. **Durasi.** `ytmusic.blood` mengisi `Track.duration_ms`, sementara `PlayerActivity.search()` dan `main.m` membaca `duration`. Gunakan milidetik numerik dari ABI dan format di batas tampilan; bedakan nilai tak diketahui dari durasi valid. Sertakan contoh `185000` → `3:05` pada kedua host.
  2. **Klik.** `Msg.TrackPicked(ix)` dan `TrackMenu(ix)` masih berbasis indeks. Bawa identitas daftar, revisi dan kunci baris atau tangkap pemetaan yang setara saat daftar dirender. Bedakan `MediaRef` dari `entryId`. Perbarui `track_rows.blood`, `track_card.blood`, konsumen `Msg`, adapter native dan tes klik. Beri kunci kontainer berbeda untuk daftar berbeda.
  3. **Batas paket.** Biarkan DTO tampilan yang ringan dapat dikompilasi di `check_waveui()`. Jika UI membutuhkan model murni baru di luar `track.blood`, tambahkan berkas yang diperlukan secara eksplisit di staging CI. Jangan ikut membawa `src/desktop`, decoder atau klien HTTP ke paket uji UI.

  **Lulus:** fixture yang sama menghasilkan ID, urutan dan durasi yang konsisten di desktop, JNI dan iOS. Uji Unicode, field hilang, JSON rusak, opcode asing, buffer kecil, ID bentrok dan menu yang ditekan setelah daftar berubah. CLI `--search` dan ABI lama tetap berfungsi.

- [ ] **F02 · Pencarian tanpa interupsi dan antrean** — F01. Urutan pengerjaan:

  1. **Pisahkan pencarian dan loading audio.** Desktop: cabang `.Search` di `events.blood` harus mengisi hasil tersendiri tanpa `stop_playback`, reset `pcm` atau mengganti `s.player.tracks`. Android: pisahkan token pencarian dari `generation` milik `select/clear`, gunakan adapter hasil sendiri dan hentikan panggilan `replace(songs)` saat pencarian sukses. iOS: pisahkan `_task` dan `_generation` per operasi; arahkan hasil ke sumber data tabel Cari tersendiri tanpa `replace:` atau `clear`. Pembatalan pencarian hanya berlaku bagi pencarian.
  2. **Satukan keputusan antrean.** Pertahankan `Player.advance()` untuk Next manual dan `finish_natural()` untuk akhir alami. Saat ini `setOnCompletionListener` dan `ended:` meneruskan akhir alami ke Next; `bw_next` tidak cukup untuk repeat-one atau shuffle. Tambahkan operasi bersama yang mengembalikan entri berikut dan perintah host. Gunakan hasil yang sama untuk pratinjau lagu berikut, tombol native, WaveUI dan kontrol OS.
  3. **Implementasikan tindakan.** Putar sekarang, Putar berikutnya, Tambah ke antrean, pilih beberapa, pindah, hapus, urungkan, kosongkan, repeat off/all/one, acak satu putaran tanpa pengulangan, pulihkan urutan dan Previous setelah 3 detik. Ganti konteks hanya lewat aksi putar eksplisit. Ganti asumsi desktop `local_file` global dengan sumber per entri. F04 menyimpan urutan dan F09 menyimpan sebagai playlist.

  **Lulus:** A/B lolos saat A berbunyi dan saat resolusi A tertunda. Uji pencarian B lalu C dengan respons terbalik, entri 0/1/banyak, dua lagu identik, hapus entri aktif, mundur setelah shuffle, Next manual vs akhir alami dan klik menu tanpa perubahan posisi. Bandingkan urutan aksi yang sama di tiga host UI.

- [ ] **F03 · Playback responsif** — F02. Pindahkan akses file, pencarian, jaringan, decode dan penulisan audio yang memblokir dari UI. Gunakan antrean kerja terbatas, pembatalan dan pemeriksaan generasi. Untuk sumber berizin, lakukan buffering bertahap, seek saat diputar/jeda, pemulihan koneksi, HLS live dengan penanda posisi langsung, dan penanganan akhir stream. Pertahankan batas memori lama sampai batas pengganti terukur. Verifikasi pergantian format dan priming AAC. Desktop: selaraskan `engine_pos` dengan `position_ms`, batas frame PCM dan awal segmen; `.SeekBack`/`.SeekFwd` saat ini hanya mengubah posisi tampilan saat jeda.

  **Lulus:** pada respons tertunda 5 detik, navigasi, Pause dan batal tetap merespons; 20 pergantian cepat hanya menyisakan satu sesi aktif. Uji offline di tengah lagu, segmen rusak, siaran berakhir, perangkat dicabut dan file panjang. Setelah seek, buktikan posisi audio pada sink uji dengan penanda sampel. Catat waktu mulai, puncak memori dan underrun terhadap baseline. Tidak ada callback lama yang membunyikan lagu sebelumnya.

- [ ] **F04 · Penyimpanan dan pemulihan** — F02. Buktikan penyimpanan transaksional pada lima target; gunakan SQLite bila binding, packaging dan lisensi lolos, atau snapshot atomik berversi untuk tahap awal. Pisahkan profil tamu/akun, buat migrasi dan pemulihan jika tulis gagal. Simpan antrean dan posisi saat jeda, pindah lagu, checkpoint berkala dan penutupan. Pulihkan dalam keadaan jeda. Android memakai `ACTION_OPEN_DOCUMENT`: pertahankan grant yang diizinkan dan tangani pencabutannya. Pemilih iOS memakai `asCopy:YES`: pastikan salinan yang dibutuhkan tersedia di lokasi persisten. Pulihkan sesi sebelum mengirim status ke kontrol yang baru terpasang.

  **Lulus:** tutup paksa lalu buka kembali; entri aktif, duplikat, repeat, acak dan posisi pulih. Uji upgrade skema, ruang habis, data korup, file dipindah, izin dicabut dan pergantian profil. Beri opsi tautkan ulang file. Hapus data profil tanpa menyentuh file asli.

### Milestone B — katalog dan koleksi yang nyata

- [ ] **F05 · Cari dan navigasi** — F01–F03, F04 untuk histori persisten. Pertahankan input di host masing-masing; kirim hasil ke model pencarian F02. Tambahkan saran dengan debounce, histori pencarian yang bisa dijeda/dihapus, koreksi bila tersedia, hasil teratas, filter Semua/Lagu/Video/Album/Artis/Playlist/Podcast/Episode, sumber perangkat/pustaka/online dan muat lebih banyak. Dukung buka URL lagu, album, artis, playlist dan episode dari salin-tempel atau share sheet. Validasi skema, host, jenis dan ID. Pencarian suara atau dengung hanya lewat kemampuan berizin dengan persetujuan mikrofon saat digunakan.

  **Lulus:** ketik tiga kueri cepat, balik urutan respons, buka dua halaman, kembali ke filter dan posisi semula. Hasil lokal tetap ada saat penyedia gagal. Tautan rusak, privat, wilayah terbatas dan penolakan izin memiliki keluaran yang dapat ditindaklanjuti.

- [ ] **F06 · Beranda dan Jelajah** — F04–F05. Di `chrome.blood` → `bw_home`, ganti satu pasangan `tracks/current` dengan data terpisah untuk riwayat, rekomendasi, filter dari penyedia dan identitas aktif. Ubah `rebuildHome` Android dan iOS dengan aturan data yang sama. Sembunyikan masing-masing bagian kosong secara independen. Saat pertama membuka tampilkan Cari lagu/Buka file. Bangun Dengarkan lagi dari riwayat yang benar-benar diputar dan Pilihan cepat dari sumber yang dijelaskan. Tambahkan chip suasana/aktivitas, rilisan baru, genre, tangga lagu per wilayah, tren, video dan bagian lanjutan jika datanya tersedia. Buat pipeline sampul dengan placeholder, pembatalan, batas ukuran, cache sesuai izin dan daftar virtual untuk koleksi besar.

  **Lulus:** pengguna baru tidak melihat lagu contoh. Pencarian saja tidak mengisi Dengarkan lagi. Filter mengubah isi, gulir memuat halaman tanpa duplikat, kegagalan satu bagian tidak mengosongkan lainnya, dan menu tiap baris menyasar item yang benar.

- [ ] **F07 · Halaman detail** — F05. Sediakan detail artis (lagu populer, diskografi, single/EP, video, terkait, bio, ikuti), album (tahun, versi, nomor disc/track, kredit), lagu/video (artis jamak, eksplisit, versi lain, terkait), playlist (pemilik, visibilitas, deskripsi, jumlah, durasi), dan tautan konser atau merchandise bila tersedia. Tawarkan putar dari baris, putar semua, acak, simpan dan bagikan sesuai kapabilitas.

  **Lulus:** dua artis bernama sama membuka data berbeda. Album multidisc tetap berurutan; item tidak tersedia dijelaskan, tidak memicu loop. Kembali dari detail bertingkat memulihkan halaman sebelumnya dan audio tetap berjalan.

- [ ] **F08 · Pustaka, riwayat dan file perangkat** — F04, F07. Bangun daftar lagu, album, artis diikuti, playlist, podcast, unduhan, disukai dan baru diputar. Tambahkan cari, filter, sort, pin bila relevan, suka/batal/tidak suka, simpan/hapus dan aksi massal. Indeks file yang dipilih, tag, sampul, folder, pindai ulang dan deduplikasi. Pisahkan file perangkat, musik unggahan pengguna dan katalog. Akses unggahan cloud hanya dengan jalur resmi yang mendukungnya.

  **Lulus:** kosongkan antrean lalu restart; pustaka tetap utuh. Menyukai, menyimpan album dan mengikuti artis punya efek masing-masing. Hapus satu riwayat atau semua, jeda pencatatan dan cek dampaknya pada Beranda. Pemindaian ulang tidak menggandakan file.

- [ ] **F09 · Playlist dan berbagi** — F08. Implementasikan buat, ubah nama/deskripsi/sampul, salin, hapus dengan konfirmasi, tambah dari hasil/album/antrean, pilih banyak, reorder, urutkan, cek duplikat dan ekspor/impor referensi lokal. Pisahkan tindakan simpan playlist orang lain dari mengedit milik sendiri. Siapkan visibilitas publik/tidak tercantum/privat serta peran pemilik, kolaborator dan pembaca untuk sinkronisasi F11.

  **Lulus:** playlist dengan lagu berulang tetap identik setelah restart dan ekspor-impor. Batalkan penghapusan, uji pembaca tanpa hak edit, serta pastikan berbagi tidak menyertakan path lokal, token atau URL sementara.

### Milestone C — akun dan pemutaran resmi

Prototipe akses hanya-baca F10 dan pemutar F12 dapat dimulai segera setelah F01. Gunakan hasilnya untuk menentukan fitur online mana yang bisa dikerjakan pada milestone B. Jika proyek API belum tersedia, lanjutkan alur lokal dengan fixture uji.

- [ ] **F10 · Akses resmi dan akun** — F01, F04 untuk penyimpanan akun. Uji `search.list` → `videos.list` → tautan/sematan valid pada tiap host. Bedakan hasil YouTube dari katalog khusus musik. Siapkan proyek API, pembatasan kunci, identitas aplikasi per OS, OAuth melalui browser sistem dengan PKCE dan pemeriksaan `state`, callback sesuai platform, scope minimal bertahap, pergantian akun/kanal, refresh tunggal, logout dan pencabutan izin. Gunakan HTTPS sistem tepercaya untuk data privat; stack HTTP/TLS desktop eksperimental belum layak untuk token. Jangan sertakan rahasia server dalam binary.

  **Lulus:** tamu dapat memakai koleksi lokal, pengguna dapat menolak login atau izin tulis, token kedaluwarsa dipulihkan sekali, dan pergantian akun saat request berjalan tidak membocorkan data. Uji kuota habis, 401/403/429 dan kegagalan jaringan. Buktikan login nyata dengan akun uji yang diizinkan sebelum mengaktifkan fitur akun.

- [ ] **F11 · Sinkronisasi dan perpindahan koleksi** — F08–F10. Petakan playlist serta item milik akun, rating video, langganan kanal dan hak akses sesuai metode terdokumentasi. Baca dahulu, tampilkan tujuan perubahan, baru aktifkan mutasi atas tindakan pengguna. Simpan ID item playlist jarak jauh, versi bila ada, ID operasi lokal dan status tertunda. Setelah timeout baca ulang sebelum mengulang penulisan. Tampilkan konflik edit/hapus; tawarkan muat versi server atau salin lokal. Sediakan impor arsip milik pengguna (misalnya Takeout) dengan pratinjau, pemetaan, deteksi duplikat, batas ekstraksi dan laporan item gagal. Pisahkan transfer sekali dari sinkronisasi.

  **Lulus:** dua perangkat mengubah urutan, respons tulis hilang, izin dicabut dan putus koneksi tidak menghasilkan duplikat atau menimpa perubahan diam-diam. Uji arsip dua kali. Tunjukkan data mana yang benar-benar kembali dari akun; jangan menyamakan histori lokal, unggahan, follow artis atau suka di Music dengan data YouTube tanpa verifikasi.

- [ ] **F12 · Pemutar YouTube dan mode video** — F01, F03, bukti akses F10 untuk rilis. Uji IFrame Player resmi pada satu host terlebih dahulu, lalu ukur dukungan dan biaya packaging per OS. Tampilkan pemutar sesuai syarat ukuran, identitas, visibilitas, branding dan iklan. Sinkronkan play/pause, waktu, seek, akhir, layar penuh, subtitle dan galat yang didukung. Hentikan audio sumber lama saat beralih. Bila embedding gagal, sediakan tautan resmi. Untuk sumber yang mengizinkan, dukung alih lagu/video atau audio/video podcast berdasarkan pasangan ID yang valid dan petakan posisi bila durasi cocok.

  **Lulus:** uji sematan valid, embedding ditolak (101/150), identitas gagal (153), minimize, pindah tab internal, ukuran sempit, autoplay ditolak dan kembali dari aplikasi lain. Tidak ada dua sumber berbunyi sekaligus. Jangan mengubah video YouTube menjadi audio-only, menutup pemutar dengan UI atau meneruskan audio tersembunyi.

### Milestone D — pengalaman mendengarkan

- [ ] **F13 · Pemutar lengkap dan lirik** — F02–F04, F07. Gunakan kembali `bw_player_controls` di desktop dan strip mobile. Sambungkan seluruh jalur aksi §2.2 ke sesi F02 termasuk saat renderer belum siap, dilepas, atau dibuat ulang. Hubungkan mini-player, pemutar penuh, progress, volume/mute, keluaran, antrean berikutnya, terkait, suka, menu, kredit, timer tidur (durasi/akhir lagu) dan pintasan keyboard. Dukung lirik teks, LRC lokal dan lirik berlisensi; sinkron per baris/kata bila ada timing, gulir otomatis, gulir manual, kembali ke baris aktif, ketuk untuk seek dan ukuran teks. Bagikan kutipan hanya sesuai hak.

  **Lulus:** seek, jeda, ganti lagu dan kembali dari latar menyelaraskan waktu di semua tampilan. Uji LRC kosong/rusak, baris pertama/terakhir, lagu instrumental, teks dua arah dan respons lirik lama. Timer menghentikan autoplay dan tidak membangunkan sesi yang sudah dihentikan. Setiap ketukan menghasilkan satu aksi, termasuk saat berganti dari fallback ke WaveUI.

- [ ] **F14 · Kontrol sistem dan kualitas audio** — F03–F04, F13. Pindahkan kepemilikan audio keluar dari umur view sebelum mengubah `onStop()` Android atau `setForeground:NO` iOS. Lepas renderer tanpa melepas sesi yang masih diizinkan. Untuk media berizin, Android: pemilik sesi di foreground service `mediaPlayback`, notifikasi, MediaSession, audio focus dan cabut headset. iOS: AVAudioSession, background audio, Now Playing, remote commands, interupsi dan perubahan rute. Desktop: media keys, Windows SMTC, Linux MPRIS dan macOS Now Playing sesuai dukungan. Atur kualitas Wi-Fi/seluler, hemat data, gapless, normalisasi dan transisi hanya jika didukung; matikan DSP saat mode langsung aktif. Tampilkan format aktual dan alasan kegagalan.

  **Lulus:** layar terkunci, telepon, Bluetooth terputus, pindah output dan kehilangan fokus tidak menggandakan audio atau memulai ulang setelah pause manual. PCM desktop langsung tetap identik pada sink uji atau gagal jelas bila format ditolak. Mixer mobile dan DSP dilabeli akurat; codec lossy tidak diklaim lossless. Uji sumber YouTube yang tidak berhak tetap berhenti saat tersembunyi.

- [ ] **F15 · Offline dan pengelola unduhan** — F04, F08, F14. Batasi pada file pengguna, enclosure podcast atau sumber dengan izin eksplisit. Sediakan unduh per item/koleksi, antrean persisten, jeda/lanjut jika server mendukung, batal, retry terbatas, Wi-Fi saja, kualitas, anggaran ruang, hapus per item/semua dan pembaruan otomatis opt-in. Tulis ke file sementara lalu verifikasi dan pindah atomik. Bedakan unduhan, cache gambar dan file asli. Untuk Smart Downloads/Offline Mixtape resmi ikuti §4.

  **Lulus:** mode pesawat memutar item siap; kehilangan jaringan, restart, disk penuh, perubahan berkas sumber dan kedaluwarsa hak memberi status tepat. Pembersihan tidak menghapus file pengguna. Uji penolakan unduh untuk item tanpa izin sebelum transfer dimulai.

- [ ] **F16 · Podcast** — F04–F08, F13; F15 untuk offline. Tambahkan acara, episode, ikuti, episode baru, simpan untuk nanti, urutan, progres per episode, sudah diputar, lanjutkan, kecepatan, lompat maju/mundur, bab dan transkrip bila tersedia. Dukung RSS milik pengguna secara terpisah: jelaskan koneksi ke penerbit, validasi HTTPS dan setiap redirect, tolak tujuan privat/lokal, nonaktifkan entitas XML eksternal, batasi ukuran, rahasiakan URL feed privat dan deduplikasi GUID.

  **Lulus:** dua episode dengan judul sama menyimpan progres berbeda. Penyegaran feed tidak mengulang download. Uji episode dihapus, metadata hilang, putar panjang, timer akhir episode dan feed tanpa video. Penghapusan langganan meminta pilihan atas file yang telah diunduh.

### Milestone E — penemuan, personalisasi dan interaksi

- [ ] **F17 · Radio, mix dan autoplay** — F06–F08, F13. Untuk koleksi lokal atau data yang mengizinkan, buat radio dari lagu, artis, album atau playlist; mix favorit, penemuan, rilisan dan suasana. Sediakan pengaturan artis, variasi, familiar/baru, popularitas dan tempo bila metadata tersedia. Pisahkan saran otomatis dari antrean manual. Dahulukan pilihan pengguna, patuhi repeat dan filter eksplisit, batasi pengulangan. Beri nama **Mix BloodWave** untuk rekomendasi lokal.

  **Lulus:** seed dan fixture tetap menghasilkan urutan teruji. Uji koleksi kecil, semua item tersaring, repeat-one, autoplay mati, penambahan manual saat saran dimuat dan pergantian profil. Tidak ada loop permintaan atau pemutaran otomatis setelah pengguna menekan Stop.

- [ ] **F18 · Samples, pencarian audio dan asisten** — F05, F12, F17. Petakan pratinjau vertikal berizin ke lagu penuh, album, simpan, bagikan dan radio. Gunakan cuplikan yang disediakan untuk tujuan itu. Untuk identifikasi lagu lewat suara/dengung dan permintaan bahasa alami, buktikan penyedia, wilayah, persetujuan data dan biaya lebih dahulu. Jika disetujui, uji perintah “buat mix”, “cari podcast” dan “atur antrean” pada data yang boleh diproses; pratinjau perubahan sebelum diterapkan. Arahkan Samples, Sound Search atau Ask Music eksklusif ke tujuan resmi bila tersedia.

  **Lulus:** satu cuplikan aktif, keluar menghentikan pratinjau, penolakan mikrofon tetap memberi pencarian teks. Tidak ada audio mikrofon atau riwayat dikirim tanpa izin. Bedakan fitur yang diumumkan dari yang dapat digunakan akun uji.

- [ ] **F19 · Recap, statistik dan profil** — F04, F08. Hitung menit dengar dari waktu playback nyata, pisahkan musik/podcast dan periode bulanan, musiman, tahunan. Buat lagu/artis/album teratas, playlist kilas balik, kartu yang dapat dibagikan, lencana lokal dan pilihan nonaktif. Tentukan zona waktu dan ambang pemutaran secara eksplisit. Gunakan hanya data dengan hak pengolahan; beri label **Recap BloodWave** dan rentang data. Profil publik, lencana resmi dan statistik audiens artis mengikuti sumber resmi.

  **Lulus:** fixture lintas tahun, pause, seek, repeat, tidak ada data dan riwayat dijeda memberi total yang dapat dihitung ulang. Hapus histori memperbarui ringkasan. Pratinjau berbagi tidak memuat identitas atau riwayat privat tanpa pilihan pengguna.

- [ ] **F20 · Kolaborasi, sosial dan aktivitas** — F09–F11. Tambahkan tautan berbagi dengan waktu mulai bila didukung, buka tautan masuk, undang/cabut kolaborator, persetujuan, perubahan urutan dan akses baca saja. Evaluasi playlist bersama, voting, Taste Match, komentar/balasan, komunitas, posting, polling, profil, notifikasi aktivitas, konser, countdown, pra-simpan, rilis eksklusif dan merchandise per operasi. Gunakan deep link untuk fungsi resmi tertutup. Izin notifikasi diminta saat pengguna memilih pengingat. Jangan membuat backend sosial tanpa persetujuan pemilik proyek.

  **Lulus:** uji tautan kedaluwarsa, item privat, akses dicabut di tengah edit dan notifikasi ditolak. Aksi publik menampilkan akun dan tujuan serta memerlukan konfirmasi. Fungsi tulis sosial memerlukan penanganan moderasi, pelaporan dan blokir sebelum diaktifkan.

- [ ] **F21 · Lintas perangkat dan integrasi OS** — F11, F14. Pisahkan pemilihan output sistem dari sesi jarak jauh. Evaluasi Cast, AirPlay, speaker/TV, transfer sesi dan lanjutan antarperangkat untuk sumber yang mendukung. Sinkronkan posisi, volume, antrean, reconnect dan putus koneksi. Sediakan widget, shortcut, share target dan kontrol headset sesuai host. Android Auto, CarPlay, Wear OS, watchOS, TV dan asisten eksternal memerlukan pemeriksaan SDK, izin, perangkat serta target build terpisah bila diperlukan.

  **Lulus:** uji perangkat nyata untuk setiap integrasi yang diklaim. Pindah rute tidak menggandakan audio, putus koneksi tidak membuka speaker secara tak terduga, akun baru tidak menerima sesi lama. Catat target tambahan sebagai terblokir sampai tersedia izin dan bukti uji.

### Milestone F — kesiapan rilis

- [ ] **F22 · Pengaturan, privasi dan aksesibilitas** — terapkan sepanjang F01–F21, audit akhir di sini. Hubungkan setiap toggle ke efek nyata dan persistensi: akun, bahasa/wilayah, tema, ukuran lirik, autoplay, kualitas, transisi, penyimpanan, histori, personalisasi, privasi playlist/profil, notifikasi dan filter eksplisit. Hormati pembatasan akun diawasi dan keputusan layanan. Tautkan pengelolaan langganan, paket, bantuan, kebijakan privasi, ketentuan, izin dan hapus data ke tujuan yang tepat. Siapkan teks Indonesia dan fallback Inggris tanpa string campur aduk.

  **Lulus:** restart mempertahankan efek setiap pengaturan. Uji keyboard penuh, fokus, screen reader, kontras, teks besar, reduced motion, target sentuh minimal 48 × 48 dan layar sempit. Uji rel ikon 72 pada lebar 768 dengan shell nyata; tes grid memakai asumsi tersebut, tetapi sidebar desktop saat ini tetap 248. Uji filter yang membungkus baris pada host tanpa scroll horizontal serta TalkBack dan VoiceOver saat host berganti. Tombol yang belum berfungsi disembunyikan atau menjelaskan alasan dan langkah pemulihan.

- [ ] **F23 · Audit akhir, rollout dan rollback** — setelah audit seluruh ID. Rekonsiliasi §6 terhadap daftar fitur resmi saat rilis. Aktifkan bertahap per sumber/platform dari lokal → baca publik → akun baca → tulis terkonfirmasi → fitur lanjutan. Sediakan cara mematikan satu penyedia atau satu operasi bermasalah tanpa merusak file dan koleksi lokal. Uji migrasi pada salinan data dan pemulihan versi sebelumnya. Perbarui README, bantuan, daftar dukungan, atribusi, lisensi dan catatan rilis sesuai hasil nyata.

  **Lulus:** bukti §5 lengkap untuk cakupan rilis, tidak ada kehilangan data, regresi pemutar lokal atau kredensial terpapar. Bedakan **rilis parsial** dan **paritas terverifikasi**. Blokir klaim paritas penuh bila masih ada sel eksternal, belum diuji atau terblokir. Publikasi, signing produksi dan penambahan layanan berbayar memerlukan otorisasi tersendiri.

## 4. Matriks keputusan dan sumber resmi

Dokumentasi produk menjelaskan perilaku aplikasi resmi. Dokumentasi pengembang menentukan operasi untuk BloodWave. Tautan berikut menjadi titik pemeriksaan ulang saat mengerjakan ID terkait. Inventaris ini berbasis dokumentasi; belum ada uji akun langsung. Periksa juga [daftar lokasi YouTube Music](https://support.google.com/youtubemusic/answer/6313540?hl=en).

| ID | Acuan dan keputusan awal |
|---|---|
| F01, F23 | [Kebijakan III.D–F, III.I](https://developers.google.com/youtube/terms/developer-policies) · [Contoh kepatuhan](https://developers.google.com/youtube/terms/developer-policies-guide). Utamakan nilai mandiri pustaka lokal, pemutar dan pengelolaan file. Pastikan izin penggunaan dan retensi data, atribusi, refresh/penghapusan dan pemisahan sumber. Jangan merilis integrasi tak terdokumentasi yang belum diizinkan, scraping, penghindaran iklan, pembatasan akun atau DRM. Tinjau juga jalur CLI eksperimental sebelum distribusi. |
| F02, F12–F15 | [Paket](https://support.google.com/youtubemusic/answer/6313529?hl=en) · [Pengecualian](https://support.google.com/youtubemusic/answer/9266556?hl=en) · [Mode](https://support.google.com/youtubemusic/answer/6313574?hl=en&co=GENIE.Platform%3DAndroid) · [Kualitas](https://support.google.com/youtubemusic/answer/9076559?hl=en) · [Acak dan ulang](https://support.google.com/youtubemusic/answer/9205192?hl=en). Pengalaman musik gratis, Premium, podcast dan unggahan pribadi berbeda. Status berlangganan pengguna tidak otomatis memberi hak audio-only, latar, pemrosesan atau unduh kepada aplikasi pihak ketiga. |
| F05–F08, F13 | [Navigasi dan pencarian](https://support.google.com/youtubemusic/answer/13401025?hl=en) · [Kredit](https://support.google.com/youtubemusic/answer/13420518?hl=en&co=GENIE.Platform%3DDesktop) · [Lirik](https://blog.youtube/news-and-events/youtube-music-app-2023-guide/) · [Unggah musik](https://support.google.com/youtubemusic/answer/9716522?hl=en). Sound Search memerlukan mikrofon. Kredit bergantung metadata. Unggah musik pribadi dilakukan lewat komputer di layanan resmi. Jangan gunakan `videos.insert` untuk menggantikan unggah koleksi privat Music. |
| F09–F11, F20 | [Referensi REST](https://developers.google.com/youtube/data/reference/rest) · [search.list](https://developers.google.com/youtube/data/reference/rest/v3/search/list) · [videos.rate](https://developers.google.com/youtube/data/reference/rest/v3/videos/rate) · [posts.list](https://developers.google.com/youtube/data/reference/rest/v3/posts/list). Verifikasi metode playlist, playlistItems, subscriptions, komentar dan rating. Postingan dapat terbatas pada proyek uji. Tidak ditemukan metode publik setara untuk semua bagian personal Music, lirik sinkron, radio personal, Ask Music atau Recap. |
| F10 | [Persiapan](https://developers.google.com/youtube/data/getting-started) · [OAuth desktop](https://developers.google.com/identity/protocols/oauth2/native-app) · [Kuota resmi](https://developers.google.com/youtube/data/determine_quota_cost). Periksa kuota proyek dan biaya halaman berikutnya. Batasi permintaan per interaksi; jangan panggil pencarian berbayar kuota untuk setiap huruf. |
| F11 | [Transfer](https://support.google.com/youtubemusic/answer/14729358?hl=en) · [TikTok](https://support.google.com/youtubemusic/answer/16112512?hl=en) · [Skema](https://developers.google.com/data-portability/schema-reference/youtube) · [Cakupan OAuth](https://developers.google.com/identity/protocols/oauth2/scopes) · [Persetujuan dan alur](https://developers.google.com/data-portability/user-guide/introduction) · [Pemisahan cakupan](https://developers.google.com/data-portability/user-guide/configure-oauth) · [Wilayah dan Takeout](https://support.google.com/accounts/answer/14452558). Data Portability memiliki proses persetujuan dan otorisasi terpisah. Indonesia belum tercantum saat pemeriksaan. Perlakukan pengiriman dari aplikasi mitra sebagai integrasi khusus. |
| F12, F21 | [Kontrol dan galat](https://developers.google.com/youtube/iframe_api_reference) · [Syarat pemutar](https://developers.google.com/youtube/terms/required-minimum-functionality) · [Perangkat](https://support.google.com/youtubemusic/answer/9231765?hl=en). Sematan minimal 200 × 200 px dan tetap terlihat, tanpa overlay penghalang. Autoplay hanya saat lebih dari separuh terlihat, maksimal satu pemutar otomatis. Periksa identitas klien pada WebView. Gunakan tautan resmi bila syarat tidak terpenuhi. |
| F15–F16 | [Android](https://support.google.com/youtubemusic/answer/6313535?hl=en&co=GENIE.Platform%3DAndroid) · [iOS](https://support.google.com/youtubemusic/answer/6313535?hl=en&co=GENIE.Platform%3DiOS) · [RSS](https://support.google.com/youtubemusic/answer/13946190?hl=en). Smart Downloads dan Offline Mixtape mempunyai cakupan berbeda. RSS resmi memiliki batas usia dan fitur tersendiri. Jangan menyalin aturan masa berlaku layanan ke file pengguna. |
| F17–F18 | [Samples](https://support.google.com/youtubemusic/answer/13468882?hl=en) · [Mix](https://support.google.com/youtubemusic/answer/15165061?hl=en) · [Persyaratan](https://support.google.com/youtubemusic/answer/17090260?hl=en) · [Pengumuman 2026](https://blog.youtube/news-and-events/made-on-youtube-music-new-discovery-features/). Cek Music Tuner, mix personal/kustom, Ask Music, pengaturan antrean lewat suara dan panduan podcast mingguan per perangkat, akun dan tahap peluncuran. |
| F19–F20 | [Playlist desktop](https://support.google.com/youtubemusic/answer/7205933?hl=en&co=GENIE.Platform%3DDesktop) · [Berbagi](https://support.google.com/youtubemusic/answer/9198182?hl=en) · [Recap](https://support.google.com/youtubemusic/answer/11418178?hl=en) · [Lencana](https://support.google.com/youtubemusic/answer/15401528?hl=en) · [Komunitas](https://support.google.com/youtubemusic/answer/17004488?hl=en) · [Metrik](https://support.google.com/youtubemusic/answer/15621827?hl=en) · [Konser](https://blog.youtube/news-and-events/celebrating-10-years-of-youtube-music/) · [Fitur penggemar](https://blog.youtube/news-and-events/made-on-youtube-music-fan-features/). Periksa Taste Match di web dan ponsel secara terpisah. Statistik lokal tidak mewakili audiens global atau riwayat lintas layanan. |

## 5. Verifikasi wajib untuk setiap perubahan

**Build, tes otomatis dan packaging hanya di runner standar GitHub Actions.** Gunakan [CI](../.github/workflows/ci.yml) dan [skrip verifikasi](../scripts/ci/verify.py). Untuk branch yang sudah di remote dan eksekusi yang diizinkan:

```sh
gh workflow run ci.yml --ref <branch>
gh run list --workflow ci.yml --branch <branch> --limit 5
gh run view <run-id> --json headSha,conclusion,jobs,url
gh run download <run-id> --name bloodwave-windows-x86_64.zip --dir <folder-baru>
```

Cocokkan `headSha` dengan commit yang diuji. Pada Windows gunakan ZIP CI dari SHA tersebut; jangan memasang toolchain atau membangun ulang lokal. Jika perubahan belum tersedia di remote, catat CI tertunda. Hindari push atau tag tanpa otorisasi.

### 5.1 Tiga tahap build yang harus tetap lolos

Periksa [verify.py](../scripts/ci/verify.py) dan [panduan WaveUI](WaveUI.md) saat mengubah lokasi modul. Ketiga tahap berikut melengkapi build desktop normal dari `package.blood`.

| Tahap | Isi dan syarat lulus |
|---|---|
| 1. `check_waveui()` di Linux | `scripts/ci/waveui/package.blood` menguji `src/waveui`, `src/ui` dan `src/core/track.blood` secara terisolasi. Pertahankan `ui.FakeShell` untuk uji baris vs menu, grid, grapheme sampul, tombol dan pemetaan aksi tanpa GPU. |
| 2. `mobile_package()` untuk kedua target mobile | Manifest awal `platforms/mobile/package.blood` menguji `src/core`, `src/mobile`, `src/waveui/layout`, `ytmusic.blood` dan `resolve.blood` tanpa host grafis. Daftarkan parser murni baru yang berada di luar direktori yang disalin otomatis. |
| 3. `stage_ui_host()` → `build_mobile()` | Verifikasi SHA-256 arsip Blood yang dipin, sertakan `LICENSE-Blood`, salin `src/ui` dan `src/waveui`, pasang `platforms/mobile/waveui/<platform>.blood` sebagai `ui_host.blood` dan gunakan manifest `<platform>.package.blood`. Build paket `bloodwave`. Cek simbol dan header untuk `bw_version_code`, `bw_active_line`, `bw_mobile`, `bw_next`, `blood_{android,ios}_{open,close,event,snapshot}` sesuai OS dan `bw_register_view` di Android. |

Android menerapkan `android_host.py` saat staging dan mengompilasi sumber `BloodView` beserta Java aplikasi lewat `android.sh` dan `javac`. iOS membangun library simulator terpisah, menerapkan `ios_host.py` di `apple.sh` lalu menyertakan `BloodViewController.m` melalui `WaveControls.m`. Verifikasi patch pada arsip yang dipin ketika memperbarui Blood. Pertahankan pin toolchain, patch, lisensi dan ekspor selaras.

### 5.2 Bukti per platform

| Lingkup | Bukti minimum |
|---|---|
| Logika bersama | Tambah `*_tests.blood` di namespace terkait. Jalankan `blood check`, `blood test`, lint dan actionlint via CI. Gunakan stub HTTP dan fixture sintetis untuk hasil normal, rusak, terbatas, kedaluwarsa dan respons terlambat. Jangan bergantung pada YouTube aktif di CI. |
| Desktop | Windows x86_64, Linux x86_64/Vulkan dan macOS arm64: jendela terlihat, `--self-test`, `--engine-selftest`, perbandingan WebM/Opus dan HLS/TS/AAC terhadap WAV, cakupan sampel ≥90%, path berspasi. Tambah pengujian interaksi pada layar yang berubah. |
| Android | ARM64 API 28+, ekspor ABI, APK/AAB, signature, alignment, emulator dan `platforms/android/tests/PlaybackTest.java`. `android-smoke.sh` mewajibkan `playback=passed` dan `waveui=passed`. Tambahkan skenario terpisah untuk fallback native dan eksplorasi sentuh agar tes renderer tetap ketat. Uji upgrade data dengan fixture migrasi atau kunci uji yang konsisten; kunci CI sekali pakai dapat memerlukan uninstall yang menghapus data. |
| iOS | Header dan library, app simulator, IPA perangkat, `scripts/ci/ios-smoke.py` harus melihat `BloodWave WaveUI frame OK` dan `BloodWave playback OK`. Uji tambahan harus memeriksa aksi dan fallback, karena adanya frame dan progres AVPlayer belum membuktikan respons terhadap sentuhan. IPA unsigned memerlukan provisioning untuk verifikasi fisik. |
| Desain dan aksesibilitas | Bandingkan screenshot dan diff `scripts/ci/ui-refs/` pada 1440 × 832 dan 412 × 892. Uji juga 1200, 768, 460 dan 320, teks besar, antrean terbuka, offline dan kosong. Uji `bw_quick_grid` pada lebar bersih 1128/776/372 (3/2/1 kolom) dan kontrol mobile pada 288/304/412. Periksa area yang dimask CI dengan fixture UI terpisah. Jangan longgarkan ambang agar lolos. Jika layout berubah, sinkronkan komponen dan ekspor sesuai `DESIGN.md`. |
| Akun dan perangkat | Tes live terpisah dengan persetujuan dan akun uji. Catat wilayah, tipe akun, versi OS, sumber dan hasil tanpa data privat. Uji perangkat fisik untuk interupsi, speaker, remote, cast dan background. Simulator atau fixture saja belum membuktikan fitur tersebut. |
| Rilis | Tinjau lisensi MIT proyek, BSD Opus, GPLv2 FAAD2 pada binary terkait dan dependensi tambahan. Verifikasi artefak dan `SHA256SUMS.txt`, migrasi, pemulihan, serta jalur rollback tanpa menghapus data. |

## 6. Catatan progres dan serah terima agen

Tambahkan baris per hasil yang berbeda. Pisahkan OS, jenis akun atau sumber bila hasilnya berbeda. Gunakan status `belum mulai`, `berjalan`, `lulus`, `gagal`, `terblokir` atau `tidak berlaku`. Sertakan tautan run/artefak atau langkah reproduksi, alasan blokir dan syarat untuk melanjutkan. Jangan simpan kredensial.

| ID / subfitur | Platform · sumber · akun | Jalur | Status | Bukti / hambatan | Tindakan berikut |
|---|---|---|---|---|---|
| F00 / baseline | Semua · lokal · tamu | lokal | berjalan | Kode dan staging diperiksa pada `966a338`. CI untuk integrasi ini belum dijalankan. | Cocokkan isi revisi dengan §5.1 dan reproduksi A/B. |
| F01 / durasi | Android, iOS · katalog | lokal | belum mulai | ABI menghasilkan `duration_ms`, kedua host membaca `duration`. | Tambah fixture durasi dan uji format tampilan. |
| F02 / permintaan bersamaan | Android, iOS · fixture | lokal | belum mulai | Pencarian dan resolusi berbagi generasi; iOS juga berbagi task. | Uji pencarian B sebelum resolusi A selesai. |
| F10 / akun | Semua · YouTube · akun uji | resmi | belum mulai | Perlu konfirmasi proyek, OAuth dan kuota | Uji baca publik sebelum meminta scope akun |
| F18 / Ask Music | Ponsel · Music · Premium | eksternal | terblokir | Belum ditemukan metode publik setara | Verifikasi tujuan resmi dan ketersediaan per wilayah |

**Format akhir sesi:** ID yang disentuh, perubahan perilaku pengguna, file, SHA dan hasil CI, bukti manual, keterbatasan, cara rollback, ID berikutnya dan tes pertama yang harus dijalankan. Untuk sesi lanjutan, baca tabel ini, periksa perubahan sejak SHA terakhir dan lanjutkan dari kriteria pertama yang belum terbukti.
