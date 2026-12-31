# Kiểm Toán Toàn Diện 6 Fork Cộng Đồng SimpMusic cho AG Player

**Ngày kiểm toán:** `2026-12-30` (cập nhật trạng thái thực tế: `2026-12-31`)  
**Baseline AG Player mới nhất:** App `2c9505f68745c090fdf2c9070a995f7fd175acfe` · Core `3d99081b8ddd1c20fe9d6e9c1dea982059c0011b` (`qa-78`: Android `2.9.0 (78)` / Windows `2.9.0.12`, **638/638 unit tests PASS**)  
*(Mốc kiểm toán ban đầu: `qa-73` — App `cce66fe72a22181e18277f24666df1d149b51a34` · Core `de2918fc85e95996921192e822c4583a2af34885`)*  
**Phương pháp:** Đọc trực tiếp lịch sử commit, `.gitmodules`, branch ẩn (`joseo:core`, `cuong-tran/simpmusic_core`), diff/file stats và tài liệu gốc (`FORK.md`, `CLAUDE_MUSIKKU.md`, `CHANGELOG.md`) qua GitHub API, sau đó đối chiếu với mã nguồn thật của `AG-Player` và `AG-Player/core`.

| # | Dự án | App Repo (branch) | Core Submodule (`.gitmodules`) | Đã quét | Non-maxrave |
| --- | --- | --- | --- | --- | --- |
| 1 | **Nhạc Nhẽo** | `baotrq/project-2b` (`main`) | `baotrq/core` (`main`) | 400 + 400 | 180 (126 baotrq) + 95 (38 baotrq) |
| 2 | **Muzix** | `jpcmpc123/Muzix` (`main`, `v1.0.145`) | `maxrave-dev/core` | 400 | 271 (250 jpcmpc) |
| 3 | **ShiroiKuma Ongaku Otsu** | `ShiroiKuma0/shiroikuma-ongakuots` (`custom`) | `ShiroiKuma0/shiroikuma-ongakuots-core` (`custom`) | 400 + 400 | 120 + 51 (4 Android Auto) |
| 4 | **Joseo** | `SrCapuchino/joseo` (`main`, `b29975913`) | `SrCapuchino/joseo` (**branch `core`**!) | 400 + 25+ | 87 (33 joseo) + 25+ core |
| 5 | **Musikku** | `cuong-tran/Musikku` (`musikku`, `2.9.0`) | **`cuong-tran/simpmusic_core`** | 400 + 30 | 77 (42 cuong) + 10 core |
| 6 | **SimpMusic Tasker** | `david007co/SimpMusic` (`feature/tasker-playlist-intent`) | `maxrave-dev/core` | 400 | 69 (18 david) |

> **Quy ước trạng thái trong AG Player:**
> - **ĐÃ CÓ** — tính năng/bản vá đã tồn tại sẵn trong nền `AG-Player 2.9.0` (hoặc đã xác minh lại trực tiếp trong mã nguồn).
> - **ĐÃ LÀM (`qa-7x`)** — đã tích hợp, nối dây và kiểm thử trong bản `qa-7x` tương ứng (`qa-73` → `qa-78`).
> - **HOÃN** — chưa tích hợp vì ngoài phạm vi thiết bị hiện tại (vd: Wear OS).
> - **KHÔNG NÊN LẤY / LOẠI TRỪ** — đã bị revert, phụ thuộc dịch vụ cloud ngoài, API jar hiện tại không hỗ trợ, hoặc thuộc nền tảng/brand không áp dụng (iOS, Mac, Compose Desktop cũ, LED, branding riêng).

---

## 0. Hàng đợi mới (`maxrave-dev`) & đề xuất khôi phục *"Đã phát trước đó"*

- **Tác giả:** **`maxrave-dev`** (tác giả gốc SimpMusic), ngày `2026-12-28`:
  - App commit: `6ef19ad7238d5abaaac4a5030578a73c3d8ad490` (*"feat: make the queue work like Spotify's, let AI apps use SimpMusic on Desktop, open listening sessions, drop car lights, and bump core"*)
  - Core commit: `ccd3a555e4be8df2b4d9b07589071b70117b56f3` (*"feat: make the queue work like Spotify's, add AI tools and listening sessions, and fix playlists that lost songs"*)
- **Tại sao không thấy các bài hát trước đó đã phát trong danh sách hàng đợi?**
  - Trong mã nguồn hiện tại (`QueueList.kt:133` và `QueueListState.kt:73-74`):
    ```kotlin
    val upcoming = remember(data?.listTracks, current, playingIndex) { data?.upcomingAt(fallbackIndex).orEmpty() }
    internal fun QueueData.Data.upcomingAt(fallbackIndex: Int): List<Track> =
        if (playingIndex >= 0) upcoming else listTracks.drop(fallbackIndex + 1)
    ```
  - Cả `QueueSheet.kt` lẫn `AppleMusicQueueView.kt` đều chỉ hiển thị `upcoming` (các bài **sắp phát** sau bài hiện tại), giống hệt UX *"Next in queue / Next from..."* của Spotify.
- **Trạng thái *"Đã phát trước đó"* — ĐÃ LÀM (`qa-74` / xác nhận lại `qa-75`):**
  - Đã thêm mục **thu gọn mặc định** *"Đã phát trước đó"* (`Previously played`) ở đầu `QueueList.kt` (`QueueData.Data.previousAt()` + `QueueListHistoryTest.kt`). `AppleMusicQueueView.kt` dùng chung `QueueList(...)` nên tự động có sẵn.
  - Bấm vào bài đã phát -> phát lại đúng dòng đó trong queue mà không phá tính năng kéo-thả/xóa của `upcoming`.
  - Đồng bộ nhãn tiếng Việt/Anh (`previously_played_in_queue`).
  - *Đã kết hợp sửa lỗi từ Joseo `93d0e74` và `b37c589` trong `qa-74` để hàng đợi không bị hụt bài.*

---

## 1. Nhạc Nhẽo (`baotrq/project-2b` + `baotrq/core`)

Tổng quan: `baotrq/core` đang **59 commit ahead / 20 behind** `maxrave-dev/core` (`multiplatform`). Đã rà toàn bộ 126 commit `baotrq` trên `project-2b` và 38 commit `baotrq` trên `core`.

### 1.1. `baotrq/core`

| Mã commit | Ngày | Chức năng của commit | Lý do cần tích hợp | Trạng thái AG Player |
| --- | --- | --- | --- | --- |
| `9854388` | 2026-12-27 | `PlaylistImportRepositoryImpl.kt` (+34/-16): **tìm bài hát khi import playlist ở chế độ signed-out trước**, sau đó mới fallback signed-in | Tránh lỗi cá nhân hóa YouTube ẩn bài gốc (vd: 7/27 bài khớp khi đăng nhập -> khớp đủ khi chưa đăng nhập) | **ĐÃ LÀM (`qa-76`)** — triển khai trong `Ytmusic.search()` / `YouTube.search()` (`setLogin`), `SongFinder.find(signedOutFirst = true)` và `ImportRepositoryImpl.importLinkFile()` (+ `SongFinderTest.kt`) |
| `91672c9` | 2026-11-26 | `DatabaseDao.kt`, `LocalPlaylistRepositoryImpl.kt`: **xóa đúng 1 bản sao được bấm** khi 1 bài xuất hiện trùng trong local playlist & YouTube entry | Hiện xóa dễ mất nhầm tất cả hoặc sai dòng trùng | **ĐÃ CÓ** (`removePairSongFromLocalPlaylist`) |
| `302a20b` | 2026-11-26 | `MediaServiceHandlerImpl.kt`, `DatabaseDao.kt`, `LocalPlaylistRepositoryImpl.kt`: **shuffle local playlist trên toàn bộ các dòng** | Đảm bảo phát ngẫu nhiên thật cả playlist dài thay vì chỉ xáo trộn phần đầu | **ĐÃ CÓ** (`shufflePlaylist(firstRowId: Int)`) |
| `f37774b` | 2026-11-13 | `MusicDatabaseMigrations.kt` (+130), `MusicDatabaseMigrationPathTest.kt` (+49): **đăng ký manual Room migrations trên mọi platform (không chỉ Android)** | Chống lỗi Room nhảy tham lam (greedy hop) gây dead-end mất DB khi nâng cấp từ bản cũ trên Desktop/JVM | **ĐÃ LÀM (`qa-74`)** — `musicDatabaseManualMigrations()` + `MusicDatabaseMigrationsTest.kt` |
| `ba10255` | 2026-11-13 | `PlayerProxySelector.kt` (+71), `Media3ServiceModule.kt`: **proxy selector động cho OkHttp của Media3**, bật/tắt proxy không cần restart app | Tiện lợi nếu dùng proxy/VPN cục bộ trên Android | **ĐÃ CÓ** (`applyAppNetwork`) |
| `b38a14b` | 2026-11-25 | `YouTubeCaptionTrack.kt`, `YouTube.kt`: **chọn YouTube transcript riêng từng bài, mặc định theo ngôn ngữ hát** | YouTube trả caption theo thứ tự ngẫu nhiên, hay bị chọn nhầm bản dịch tiếng Anh | **ĐÃ LÀM (`qa-75`)** — `CaptionTrack.languageCode`, `selectCaptionTrack()` + `CaptionTrackSelectionTest.kt` |
| `929d42a` | 2026-10-17 | 25 file: **session gating khi mở app mạng yếu (`YouTubeSession`)**, Car mode player/downloads, download fixes | Tránh 4 request Home chạy đua trước khi cookie/locale sẵn sàng trên mạng 4G/xe yếu | **ĐÃ LÀM (`qa-75`)** — session gate nạp `cookie`/`authUser`/`pageId` trước `getMixedForYou()` |
| `cdb6cd2` | 2026-11-02 | Giữ query `recent songs` cho Recently played, Search và Car mode | Hỗ trợ duyệt nhanh bài vừa nghe trên xe | **ĐÃ LÀM (`qa-78`)** — nút `RECENT` (*"Vừa phát"*) offline trong `SimpleMediaSessionCallback.kt` |
| `6a3001c` | 2026-11-09 | `fix(auto)`: phát ngay kết quả tìm kiếm được bấm và giữ player khi media list rỗng | Cải thiện độ ổn định Android Auto | **ĐÃ CÓ** — xác minh guard đầy đủ trong `CarUiExt.kt` (`playViaBrowser`) |
| `74fa662` | — | Previous restart bài đầu (trừ radio dưới Repeat All), Next/Previous bỏ qua Repeat One, không seek live stream | Hành vi nút Next/Prev chuẩn hơn trên vô-lăng xe | **ĐÃ LÀM (`qa-77`)** — guard `!isCurrentTrackLive()` cho cả `seekToPrevious`, `seekBack` và `seekForward` |
| `9fd2ea4` | 2026-12-04 | `RecordingMatch.kt`: chỉ nhận lời/canvas đúng bản thu (chống remix/live) | Tránh lệch lời remix/live | **ĐÃ LÀM (`qa-73`)** — `TrackMatch.kt` (+ gấp dấu tiếng Việt, `cappella`/`acapella`/`lofi`/`version`, trừ tên nghệ sĩ) |
| `9ad0431` | 2026-12-24 | Chọn lời theo ngôn ngữ trước + thêm YouLyPlus/Unison | Ưu tiên lời đúng ngôn ngữ | **ĐÃ LÀM (`qa-73` + `qa-78`)** — `LyricsLanguageMatch.kt` (`qa-73`) + provider `YouLyPlus` (`qa-78`, `YouLyPlusParserTest.kt`) |
| `1cee67e` | 2026-11-14 | Word-by-word lyrics từ LRCLIB (`LyricsfileParser.kt`) | Lời từng từ từ LRCLIB | **ĐÃ CÓ** (`LyricsfileParser.kt` đã có trong `core`) |
| `bdbe27f` | 2026-11-08 | Bỏ precached player bị lỗi khi crossfade | Chống im lặng khi crossfade | **ĐÃ LÀM** (`core #55`) |
| `790ea02` / `93c8a85` | 2026-12-04 | Emit lỗi `Mix for you` và shuffle Liked Music | Hết kẹt Loading màn hình Mix | **ĐÃ LÀM (`qa-73` + `qa-74` + `qa-75`)** — `core #63`, sửa `parseCookieString()`, `isUsingReferer = useLogin`, lỗi vi-VN thân thiện, cold-start session gate *(chưa test tài khoản thật trên điện thoại)* |
| `f068565` / `4a18690` / `5d24dfa` / `88f58c3` | 2026-11-14 | Library sync, 8D audio, precache fixes, SoundCloud waveform | Tính năng upstream 2.6.0 | **ĐÃ CÓ** từ nền `2.9.0` |
| `8080c38` -> `d5ae82e` | 2026-11-06/12 | Tải stream kiểu mới -> **đã bị revert** | Gây regression phát nhạc | **LOẠI TRỪ** |
| `a4e7c59` -> `a15fd60` | 2026-10-16 | AutoMix đổi thứ tự radio theo tempo/key -> **đã bị revert** | Không ổn định | **LOẠI TRỪ** |
| `c8af70a`..`7b183a9` | 2026-12-06..25 | Toàn bộ stack iOS/AVPlayer/iPhone | Chỉ cho iOS | **KHÔNG ÁP DỤNG** |
| `53ad6d7` / `a0a3605` | 2026-12-25 | Matched music videos (khớp MV bằng âm thanh) | Lớn, chưa cần cho nghe nhạc/xe | **ĐÃ LÀM (`qa-78`)** — `MusicVideoMatch.kt` (`pickMatchingMusicVideo`) + `MusicVideoMatchTest.kt` |
| `ebd645d` | 2026-12-04 | AI translation list model động, mặc định Gemini 3 Flash | Tiện nếu dùng dịch lời AI | **ĐÃ LÀM (`qa-77`)** — `listModels()` đã có sẵn, nâng cấp default Gemini `gemini-2.0-flash` → `gemini-2.5-flash` |
| `076ecd1` / `2017f4a` | 2026-10/11 | Đồng bộ cookie/đăng nhập + settings theo allowlist | Rủi ro bảo mật nếu không thiết kế cẩn thận | **LOẠI TRỪ PHẦN COOKIE; ĐÃ LÀM PHẦN SETTINGS (`qa-78`)** — `SettingsProfileCodec.kt` chỉ xuất/nhập giao diện & màu xe, không chạm cookie/token |

### 1.2. `baotrq/project-2b`

| Mã commit | Ngày | Chức năng của commit | Lý do cần tích hợp | Trạng thái AG Player |
| --- | --- | --- | --- | --- |
| `cb48e9d` | 2026-12-27 | Đi kèm `core 9854388`: fix import Spotify/Apple Music sót bài | Đảm bảo UI + repo khớp nhau | **ĐÃ LÀM (`qa-76` + `qa-77`)** — signed-out-first search, nhịp nghỉ `120 ms` & hiện danh sách bài thiếu |
| `f7a41d8` | 2026-12-04 | Đi kèm `core 91672c9` & `302a20b`: shuffle Liked Music/offline/local, xóa 1 bản sao | Đồng bộ với core fix | **ĐÃ CÓ** |
| `db61378` | 2026-12-04 | **Tìm kiếm xuyên suốt mọi trang Settings** + công tắc tắt chữ chạy (marquee) | Cực tiện khi Settings nhiều trang & lái xe ít phân tâm | **ĐÃ CÓ** (`LocalSettingSearch`, `searchKey`, `SettingSearchKeyTest.kt`, `scrollLongText` / `setTitleMarquee`) |
| `9f6e4a6` | 2026-12-25 | Guard skip-race lời bài hát trong `SharedViewModel.kt` | Chống row bài cũ hủy lời bài mới | **ĐÃ LÀM (`qa-73`)** |
| `9f41f91` | 2026-12-25 | Search Top Result | Thẻ kết quả hàng đầu ở tab Tất cả | **ĐÃ LÀM (`qa-73`)** (`SearchTopResult.kt`) |
| `3d40725` | 2026-12-24 | Lyrics language-first + provider sheet | Chọn lời theo ngôn ngữ | **ĐÃ LÀM (`qa-73`)** (`LyricsLanguageMatch.kt`); `LyricsSourcesSheet.kt` giữ nguyên bản hiện có |
| `5932421` | 2026-12-27 | Widget mới cho iOS/Mac/Android | Làm gọn widget | **ĐÃ LÀM (`qa-73`)** — Việt hóa 3 Glance widget (`values-vi/widget_strings.xml`) |
| `3afdb00` | 2026-12-24 | Viết lại 5 màn hình Library/Playlist/Album/Import | UI thống nhất nhưng diff cực lớn (>2.000 dòng) | **KHÔNG NÊN LẤY** — tránh regression diện rộng trên bản ổn định |
| `b35fd43` | 2026-12-27 | Fix tab Library mở Search trên điện thoại | Do cấu trúc stacked-tab riêng của Nhạc Nhẽo | **KHÔNG ÁP DỤNG** |
| `b8c9cda` / `8a71131` / `8c0b972` | 2026-12-25 | Video mode / live ambient / fullscreen | Tính năng video nặng, không ưu tiên trên ô tô | **KHÔNG ÁP DỤNG / GIỮ NGUYÊN** (đã có `Watch video` hiện tại) |
| `8188416` | 2026-11-26 | Wear OS remote | Chỉ cần nếu dùng đồng hồ Wear OS | **HOÃN** (ngoài thiết bị hiện tại) |
| `f1abc1a` / `8f55fb9` / `8958cb6` | 2026-11/12 | Windows Compose / Conveyor / Temurin / setup.exe | AG Player đã chuyển sang **Rust/GPUI + MSIX** | **KHÔNG ÁP DỤNG** |
| `4a3afe5` / `197ac2d` / `6e0d0a0` / `aaac845` | 2026-11/12 | Branding Nhạc Nhẽo, popup donate | Không thuộc AG Player | **LOẠI TRỪ** |

---

## 2. Muzix (`jpcmpc123/Muzix`, `main`, `v1.0.145`)

Core submodule vẫn trỏ **`maxrave-dev/core`**, nên mọi cải tiến nằm trực tiếp trong repo app (`250` commit riêng của `jpcmpc23`, phát triển cực nhanh).

| Mã commit | Ngày | Chức năng của commit | Lý do cần tích hợp | Trạng thái AG Player |
| --- | --- | --- | --- | --- |
| `28e0407` | 2026-12-29 | `v1.0.140` — **sửa pin, WakeLock, background video codec, và Wi-Fi wakeup** (`DeviceVolumeController.android.kt` + `libs.versions.toml`) | Rất giá trị cho Android phát nhạc dài trên ô tô (giảm nóng máy, hao pin và rớt Wi-Fi) | **ĐÃ LÀM (`qa-74`)** — `repeatOnLifecycle(Lifecycle.State.STARTED)` trong `DeviceVolumeController.android.kt` |
| `9d137d2` | 2026-12-29 | `v1.0.141` — **xóa nháy đen khi resume, trễ 1 giây và thu nhỏ ảnh khi swipe animated artwork** (`MediaPlayerView.android.kt`, `NowPlayingScreen.kt`, `NowPlayingContentAppleMusic.kt`) | Tăng độ mượt rõ rệt khi chuyển/quay lại app nghe nhạc | **ĐÃ LÀM (`qa-76`)** — bỏ lớp phủ đen đặc `Color.Black`, dùng `graphicsLayer { alpha }` trên `PlayerSurface` |
| `9140663` | 2026-12-29 | `v1.0.142` — **Spotify Canvas stills liên tục khi swipe** + overlay thu gọn kiểu Spotify | Không bị khung trắng/đen khi vuốt nhanh giữa các bài có Canvas | **ĐÃ LÀM (`qa-78`)** — `CanvasStillCache.kt` LRU 32 mục nối vào `LyricsCanvasRepositoryImpl.getAMAnimatedArtwork()` |
| `1a48536` | 2026-12-29 | `v1.0.139` — **RAM cache Frame-1** cho ảnh tĩnh & mesh của Apple Music animated artwork | Mở bài là có ảnh/nền tức thì | **ĐÃ LÀM (`qa-78`)** — `CanvasStillCache.kt` |
| `2d27afd` + `2003aa5` | 2026-11-27 / 12-13 | **Pipeline âm thanh Float32 audiophile, Vicanek 10-band EQ, ReplayGain tuyến tính, BS2B crossfeed, GR meter, Bass Mono 3 chế độ** | Chất lượng âm thanh cao cấp hơn EQ mặc định khi cắm loa xe Xforce | **ĐÃ CÓ & ĐÃ LÀM (`qa-78`)** — đã có `bs2b` crossfeed, `softLimit`, `EQ`, `Night`, `Mono`/`Balance`, `8D`, `Reverb`, `Echo`; bổ sung thêm **Bass Mono `< 120 Hz`** trong `ToneEffects.kt` + `ToneKernels.kt` |
| `99199f3` | 2026-11-26 | **Siết AudioFocus duck recovery, đồng bộ `audioSessionId` qua transition**, chuẩn hóa âm lượng | Cực hữu ích khi dẫn đường Google Maps chen tiếng trên **Android Auto**! | **ĐÃ LÀM (`qa-76`)** — sửa bug `isDucked` + `duckedVolume(...)` xuyên suốt đổi bài & crossfade (+ `DuckingVolumeTest.kt`) |
| `1e4c09a` | 2026-12-03 | **Giữ bài đang pause ở trạng thái ready** thay vì kẹt spinner loading | Khắc phục lỗi treo spinner sau khi tạm dừng lâu | **ĐÃ LÀM (`qa-77`)** — phát `onIsLoadingChanged(false)` ở `PAUSED` và `READY` không tự phát |
| `3e0f70d` + `3855e13` | 2026-12-28 | **Tối ưu GPU Liquid Glass Android** (`SharedGlassBackdrop`, Zero-FBO) | Giảm nóng máy, tụt FPS trên điện thoại tầm trung | **ĐÃ CÓ** — xác minh `LibraryScreen.kt` đã dùng `rememberBackdrop` / `layerBackdrop` làm sibling |
| `2c3908d` | 2026-12-27 | **Coil `onTrimMemory`**, bỏ extras thừa của Liked Music, ổn định playback | Giảm khả năng Android giết app khi đa nhiệm cùng Google Maps | **ĐÃ LÀM (`qa-76`)** — `onTrimMemory(level)` trong `SimpMusicApplication.kt` |
| `b2a09e4` + `6607ab0` | 2026-12-22/25 | **Chống lặp phân trang Liked Music** + giới hạn 60 phút + canonicalize VLLM | Chống vòng lặp vô hạn tải lại danh sách Thích | **ĐÃ LÀM (`qa-78`)** — `seenContinuations`, `MAX_CONTINUATION_PAGES = 100`, `canonicalizeLikedPlaylistId()` |
| `8364467` + `c7201f0` | 2026-12-19/20 | **Offline artwork persistence + cache-first playlists/albums** trên Android | Hữu ích khi mất sóng hầm/đường đèo trên xe | **ĐÃ CÓ** — `NetworkFirstInterceptor.kt` (TTL 24h + stale fallback + staged promote + `512 MB` `DiskCache`) |
| `1381778` | 2026-12-13 | Giới hạn queue hữu hạn cho downloads/device/podcasts + sửa artist/suggestions queue | Tránh queue vô hạn sai hành vi | **ĐÃ LÀM (`qa-78`)** — `QueueRules.isFiniteQueueSource()` |
| `24c4247` + `ca9e337` | 2026-11-28 | Tab **On device audio** (phát file MP3/OGG/WAV/AAC trên máy) | Tốt nếu bạn có file FLAC/MP3 offline trên điện thoại | **ĐÃ LÀM (`qa-78`)** — tab **Trên máy** (`DeviceAudio.kt`, Android `MediaStore`, Desktop `~/Music`, `DeviceAudioTab.kt`) |
| `1025037` | 2026-12-27 | `InAppUpdater` Range resume | Tính năng update | **ĐÃ CÓ** (updater riêng của AG Player đã có Range resume + RSA/SHA-256 + mDNS) |
| `f1c361f` / `899af18` / `c324c99` / `8790c59` | 2026-12-05/06 | Windows jpackage/MSI Compose, logo Muzix | AG Player dùng Rust/GPUI + brand riêng | **KHÔNG ÁP DỤNG** |

---

## 3. ShiroiKuma Ongaku Otsu (`ShiroiKuma0/shiroikuma-ongakuots` + `-core`)

Điểm mạnh: **Đồng bộ 0 commit behind upstream (`98e410ac` / `f818736`)**, tách bạch cực kỳ sạch phần riêng của fork.

### 3.1. `ShiroiKuma0/shiroikuma-ongakuots-core` (chỉ đúng 4 commit riêng!)

| Mã commit | Ngày | Chức năng của commit | Lý do cần tích hợp | Trạng thái AG Player |
| --- | --- | --- | --- | --- |
| `f1bd799` | 2026-08-16 | `SkCarColors.kt` (+79), `CarUiExt.kt` (+12), `shiroikuma_car.xml` (+28): **tách riêng bảng màu cho Android Auto** | Học kiến trúc token màu riêng (`AgCarColors.kt`) để màn hình **Xforce** có tương phản cao ban ngày/ban đêm | **ĐÃ LÀM (`qa-74` + `qa-75` + `qa-77`)** — `AgCarColors.kt` với **5 chủ đề ngày/đêm**, nối vào `LibraryTabCarScreen.kt` + picker trong `AndroidAutoScreen.kt` |
| `06ffd6d` | 2026-12-23 | **Chuyển các chuỗi tiếng Anh cứng còn sót trên màn hình xe sang string resource** (`LibraryTabCarScreen`, `MediaListCarScreen`, `NowPlayingCarScreen`, `QueueCarScreen`, `SearchCarScreen`: *Queue, Queue is empty, Search songs, No results, Nothing to show*) | Đảm bảo **100% tiếng Việt trên Android Auto** (kiểm tra thêm `addItem`/`setText`, không chỉ `setTitle`) | **ĐÃ LÀM (`qa-74`)** — Việt hóa nốt 3 chuỗi còn thiếu (`car_search_hint`, `car_no_results`, `car_nothing_to_show`) + `car_recently_played` (`qa-78`) |
| `eb95ec9` | 2026-12-20 | Tiếng Nhật cho Android Auto + gợi ý Quick-add | Dành cho bản tiếng Nhật | **LOẠI TRỪ** (AG Player dùng VI/EN) |
| `0cca61d` | 2026-12-23 | Thêm `shiroikuma.kuruma` vào danh sách car host được phép | Chỉ dùng cho app xe riêng của tác giả | **LOẠI TRỪ** (AG Player giữ Android Auto + sample host chuẩn) |

### 3.2. `ShiroiKuma0/shiroikuma-ongakuots` (App)

| Mã commit | Ngày | Chức năng của commit | Lý do cần tích hợp | Trạng thái AG Player |
| --- | --- | --- | --- | --- |
| `1cefa34` + `af2f5a1` + `77d946c` | 2026-08/09 | Trang cấu hình UI tập trung (font, màu, kích thước, bo góc) + **lưu/khôi phục từng nhóm thiết lập** + **công tắc về giao diện gốc** | Cho phép tinh chỉnh giao diện xe/điện thoại mà vẫn quay về gốc an toàn | **ĐÃ CÓ & ĐÃ LÀM (`qa-77` + `qa-78`)** — đã có `LIQUID_GLASS_TINT_KEY`, `SYSTEM_FONT_KEY`, `TEXT_SIZE_KEY`, `TITLE_MARQUEE_KEY`; bổ sung màu nhấn xe, `SettingsProfileCodec.kt` và nút **Khôi phục giao diện mặc định** |
| `33b4202` | 2026-12-08 | **Tự reload Home sau lần tải lỗi** + nhãn nút Retry | Hết màn hình trắng khi mở app lúc mạng chưa kịp lên | **ĐÃ LÀM (`qa-74`)** — `OfflineErrorState.kt` dùng `LocalContentColor.current` cho nút Retry |
| `b5c12ed` + `0693999` + `75d836d` | 2026-12-08/14 | **Quản lý versionCode theo số tracked rõ ràng + changelog riêng của fork + tách `.claude/CLAUDE.md`** | Quy trình duy trì fork siêu sạch, tránh ghi đè build cũ | **ĐÃ ÁP DỤNG** (`qa-70` → `qa-78`, `RELEASE_NOTES.md`, `RELEASE_REPORT.md`, `FORK_AUDIT_2026-12-30.md`) |
| `c2191db` / `fd4a005` / `1b86adc` | 2026-11/12 | Áp dụng theme đen-vàng & tiếng Nhật toàn app | Sở thích cá nhân tác giả | **LOẠI TRỪ** |

---

## 4. Joseo (`SrCapuchino/joseo`, `main` + branch ẩn **`core`**)

> **Phát hiện quan trọng:** `.gitmodules` của Joseo trỏ về **`SrCapuchino/joseo.git` nhánh `core`** — đây mới là nơi chứa những bản vá giá trị nhất!

### 4.1. `SrCapuchino/joseo` nhánh `core`

| Mã commit | Ngày | Chức năng của commit | Lý do cần tích hợp | Trạng thái AG Player |
| --- | --- | --- | --- | --- |
| `93d0e74` | 2026-12-29 | `UpcomingSongs.kt` (+25/-4), `UpcomingSongsTest.kt` (+58), 3 platform handlers: **hàng đợi không bị cạn/kẹt bài sau vài bài** | Vá lỗi trực tiếp của hệ thống queue mới (`ccd3a55`) | **ĐÃ LÀM (`qa-74`)** — atomic `_controlState.update`, retry `loadRelated` tối đa 3 lần (`RELATED_TRIES = 3`) |
| `b37c589` | 2026-12-29 | 3 platform handlers (+21/-4 mỗi cái): **danh sách từ Library tự nối tiếp bằng bài tương tự khi hết list** | Trải nghiệm nghe xuyên suốt trên xe mà không phải bấm chọn lại list | **ĐÃ LÀM (`qa-74`)** — radio luôn được nối bài ở `loadMoreNearTheEnd()` |
| `da379cf` | 2026-12-29 | `StandIns.kt` (+146), `StandInsTest.kt` (+115), `StreamRepositoryImpl.kt`, `MpvPlayerAdapter.kt`: **ưu tiên tuyến chạy ổn, hỏi lại link bị từ chối, tìm bản thay thế cho bài không khả dụng, tự xóa cache hỏng** | Tăng mạnh tỷ lệ phát thành công trên cả Android lẫn Desktop mpv | **ĐÃ LÀM (`qa-76`)** — `StandIns.kt` nối vào `StreamRepositoryImpl.getStream()` (+ `StandInsTest.kt`) |
| `4dc7b25` | 2026-12-23 | `UpcomingLinks.kt` (+183), `UpcomingLinksTest.kt` (+152): **chuẩn bị sẵn stream link của các bài kế tiếp trong queue** | Chuyển bài gần như tức thì, giảm ngắt quãng trên mạng yếu | **ĐÃ CÓ** — `MpvPlayerAdapter.precachedPlayers` & `CrossfadeExoPlayerAdapter` precache (`maxPrecacheCount = 2`) |
| `78de57f` | 2026-12-23 | `Extractor.android.kt` / `Extractor.jvm.kt` (+21/-1): **tự thử lại không đăng nhập (signed-out) khi bài bị từ chối lúc đăng nhập** | Khắc phục lỗi 403 / `LOGIN_REQUIRED` cá biệt cho 1 số bài | **KHÔNG ÁP DỤNG** — PipePipe jar hiện tại không expose `setYoutubePlayerClient` |
| `87e1dcb` | 2026-12-23 | `Extractor.android.kt` / `Extractor.jvm.kt` (+11/-3): **lần retry của bài này không làm đổi client của bài khác** | Chống race-condition ngẫu nhiên khi tải song song | **KHÔNG ÁP DỤNG** — PipePipe jar hiện tại không expose `setYoutubePlayerClient` |
| `b3f1ee3` | 2026-12-23 | `EvenVolume.kt` (+96), `EvenVolumeTest.kt` (+43): **chuẩn hóa âm lượng trên Desktop bằng mpv gain** | Cân bằng âm lượng giữa các bài trên Windows AG Player | **ĐÃ LÀM (`qa-74` + `qa-75`)** — `EvenVolume.kt` gắn vào primary, secondary crossfade và precache player (+ `EvenVolumeTest.kt`) |
| `3b2f163` | 2026-12-23 | `OwnVolume.kt` (+90), `PlayerVolume.kt` (+43): **âm lượng riêng trên Windows không đụng Volume Mixer hệ thống** | Hữu ích trên Windows Desktop | **ĐÃ LÀM (`qa-77`)** — `DesktopAudioPrefs.OWN_VOLUME`, `mpvVolumeTargets(...)`, `MpvPlayer.setOwnVolume()` + công tắc Desktop Settings (+ `OwnVolumeTest.kt`) |
| `6110fa1` + `05ce8ca` + `cb4ef95` | 2026-12-23 | Import playlist từ tốn (không bị rate-limit), báo rõ bài không tìm thấy, cho phép import vào Favorites | Bổ trợ hoàn hảo cho `baotrq/core 9854388` | **ĐÃ LÀM (`qa-76` + `qa-77` + `qa-78`)** — nhịp nghỉ `120 ms`, danh sách `missingTracks` cuộn trong hộp thoại, công tắc `markLiked` (thêm vào Yêu thích) |
| `dbbed27` -> `5ed0673` | 2026-12-23 | Tìm link song song -> **đã bị revert** | Gây lỗi tải stream | **LOẠI TRỪ** |
| `8de6af2` / `172d641` / `620ec23` | 2026-12-23/27 | Đồng bộ thư viện ngoài mạng qua Firebase ("sealed mailbox") + phòng nghe chung | Phụ thuộc dịch vụ cloud bên thứ 3 | **LOẠI TRỪ** (AG Player giữ private/local) |

### 4.2. `SrCapuchino/joseo` nhánh `main` (App)

| Mã commit | Ngày | Chức năng của commit | Lý do cần tích hợp | Trạng thái AG Player |
| --- | --- | --- | --- | --- |
| `ff32be9` | 2026-12-29 | `ScreenClock.kt` (+46), `PlaybackIndicators.kt`, `MiniPlayer.kt`, `NowPlayingScreen.kt`, `UIExt.kt`: **gom nhịp clock để giảm số lần redraw UI player (~20 -> ~4 fps theo báo cáo tác giả)** | Giảm nóng máy & tiết kiệm pin rõ rệt trên Android | **ĐÃ LÀM (`qa-74` + `qa-75`)** — `ScreenClock.kt`, `AudioPlayingIndicator` 25 fps, `MiniPlayer.kt` ~4 Hz |
| `c6addda` | 2026-12-29 | Con trỏ submodule tới `core 93d0e74` (nút Next không bị hết bài) | Khắc phục kẹt nút Next | **ĐÃ LÀM (`qa-74`)** |
| `f69b937` | 2026-12-29 | Con trỏ submodule tới `core b37c589` (Library list tự nối tiếp) | Phát nhạc liền mạch trên xe | **ĐÃ LÀM (`qa-74`)** |
| `29a4b55` | 2026-12-27 | Trang chủ Flow mới với moods & mixes | Ý tưởng UX hay, nhưng thay đổi giao diện Home lớn | **ĐÃ LÀM (`qa-78`)** — `FlowMoodShelf.kt` trên `HomeScreen.kt` nối thẳng `HOME_PARAMS_*` |
| `4f83d5f` / `01f2af5` | 2026-12-23 | Cập nhật Windows kể cả khi app đang mở | Đã có tương đương (`-DeferRegistrationWhenPackagesAreInUse`) | **ĐÃ CÓ** |
| `60193d4` / `ac4a6bd` / `0993d17` | 2026-12-22/27 | Firebase sync ngoài mạng, đổi brand Joseo/Musiquita | Không phù hợp định hướng AG Player | **LOẠI TRỪ** |

---

## 5. Musikku (`cuong-tran/Musikku` + **`cuong-tran/simpmusic_core`**)

### 5.1. `cuong-tran/Musikku` (App)

| Mã commit | Ngày | Chức năng của commit | Lý do cần tích hợp | Trạng thái AG Player |
| --- | --- | --- | --- | --- |
| `a920bff` | 2026-12-20 | `.claude/skills/musikku-upstream-sync/SKILL.md` (+50/-8): **bắt buộc build + test Android emulator trước mỗi lần push sync** | Ngăn lỗi compile/crash lọt lên `personal/release-candidate` | **ĐÃ ÁP DỤNG** (chạy full unit tests + build ký trước mọi release; emulator/phone test tùy thiết bị thật) |
| `b3b63da` | 2026-11-19 | **Tag version trước khi rebase/sync trên đúng nhánh fork** | Rollback tức thì nếu upstream sync gây lỗi | **ĐÃ ÁP DỤNG** (giữ nguyên mọi mốc commit `qa-70` → `qa-78` trên fork) |
| `21f2b69` | 2026-12-20 | `UpdateInstaller.jvm.kt` (+8/-2): fix `ProcessBuilder.Redirect.DISCARD` (output-only) ném lỗi khi dùng cho `redirectInput` | Ghi nhớ nếu sau này thêm Mac/Linux self-update | **KHÔNG ÁP DỤNG** (Windows AG Player dùng MSIX) |
| `ffb5f37` | 2026-11-22 | Auto-update từ GitHub Releases của fork | Updater tham khảo | **ĐÃ CÓ** (AG Player có RSA/SHA-256 + mDNS Wi-Fi relay + Range resume) |
| `a289c76` + `74e691c` + `c46199b` | 2026-10-19 | Swipe xóa file đã tải trong Downloaded + spring back khi hủy vuốt + xóa off-main-thread | Tối ưu quản lý tải xuống | **ĐÃ CÓ** (đã merge upstream `PR #2709`) |
| `db0f292` + `78192b9` | 2026-12-02 | Hiện trạng thái đang xử lý khi bấm thích YouTube Liked | UX nút Like | **ĐÃ CÓ** (đã merge upstream `PR #3006`) |
| `a2ad2aa` / `9749320` / `dc264ed` | 2026-10/11 | Bỏ popup promo, màu đỏ lá phong, Windows installer riêng | Branding Musikku | **LOẠI TRỪ** |

### 5.2. `cuong-tran/simpmusic_core`

| Mã commit | Ngày | Chức năng của commit | Lý do cần tích hợp | Trạng thái AG Player |
| --- | --- | --- | --- | --- |
| `9152ec6` | 2026-11-04 | Reset `lastException = null` trong `singleThreadedDownload` khi retry | Tránh báo lỗi giả khi tải lại thành công | **ĐÃ CÓ** (`core #53` tại `Ytmusic.kt:1525`) |
| `5207bdc` | 2026-11-04 | **Xóa file cũ trước mỗi lần tải (kể cả lần thử đầu tiên)** trong `singleThreadedDownload` | Tránh ghi đè xuyên qua file cũ / hard-link hỏng | **ĐÃ LÀM (`qa-74`)** |
| `8a340c2` / `60fbe29` | 2026-10/11 | Đổi tên notification channel & Linux MPRIS entry theo Musikku | Đã có `notification_channel_name` bản địa hóa (`core #87`) | **ĐÃ CÓ** |
| `c50e8f8` | 2026-10-16 | Không hiển thị launch banner từ upstream SimpMusic | Sạch trải nghiệm cá nhân | **ĐÃ CÓ** — xác nhận không còn banner quảng bá upstream |

---

## 6. SimpMusic Tasker (`david007co/SimpMusic`, `feature/tasker-playlist-intent`)

Nguồn đã đọc đầy đủ: `FORK.md` (`6,252 bytes`) + 18 commit riêng trên branch `feature/tasker-playlist-intent`.

| Mã commit | Ngày | Chức năng của commit | Lý do cần tích hợp | Trạng thái AG Player |
| --- | --- | --- | --- | --- |
| `c990950` + `7f85890` | 2026-10-05 | **Android Intent mở & tự phát playlist *Mix for you* theo tên** (`io.github.*.action.OPEN_PLAYLIST`, extras `playlist_name` + `request_id` chống lặp, opt-in consent, giữ nguyên nhạc nếu lookup lỗi/hủy) | Kết hợp **Tasker / MacroDroid / Samsung Modes & Routines**: *"khi Bluetooth kết nối Mitsubishi Xforce -> tự phát playlist 'My Supermix'"* (không cần đợi Gemini!) | **ĐÃ LÀM (`qa-74` + `qa-75`)** — `PlaylistIntent.kt` + lưu bền `seen_playlist_request_ids` bằng `SharedPreferences` (+ `PlaylistIntentTest.kt`) |
| `b08ad80` + `fbc0dec` + `70a7651` | 2026-10-05..12 | Watcher phát hiện release upstream + integration PR có pinned checks + CI kiểm thử trước phát hành | Chuẩn hóa quy trình giữ fork đồng bộ an toàn | **ĐÃ ÁP DỤNG** (quy trình tích hợp + release store cục bộ) |
| `96e1a24` / `a2925fb` | 2026-12-20 | Đồng bộ SimpMusic `v2.9.0` + Android SDK `37.2` trong CI | AG Player đã ở `2.9.0` mới hơn (`98e410ac`+) | **ĐÃ CÓ** |

---

## 7. Trạng Thái Lộ Trình Thực Thi (`qa-73` → `qa-78`) — ĐÃ HOÀN TẤT

### Đợt **`qa-74`** (`74` / `2.9.0.8`) — **ĐÃ LÀM**
- Mix `POST 401`, Queue *"Đã phát trước đó"*, `joseo:core 93d0e74` + `b37c589`, `baotrq/core f37774b`, `joseo:core b3f1ee3`, `cuong-tran/simpmusic_core 5207bdc`, `ShiroiKuma 06ffd6d` + `f1bd799` + `33b4202`, `joseo ff32be9`, `Muzix 28e0407`, `SimpMusic Tasker c990950`.

### Đợt **`qa-75`** (`75` / `2.9.0.9`) — **ĐÃ LÀM**
- Nối dây `AgCarColors.Accent`, `ScreenClock.atScreenPace()`, `EvenVolume.apply()` (secondary/precache), `baotrq/core b38a14b` (`selectCaptionTrack`), `baotrq/core 929d42a` (Mix cold-start session gate), `PlaylistIntent` lưu bền `SharedPreferences`.

### Đợt **`qa-76`** (`76` / `2.9.0.10`) — **ĐÃ LÀM**
- `baotrq/core 9854388` + `joseo:core 6110fa1` (signed-out-first search + pacing), `joseo:core da379cf` (`StandIns`), `Muzix 99199f3` (`isDucked` Android Auto), `Muzix 9d137d2` (bỏ nháy đen Video/Canvas), `Muzix 2c3908d` (Coil `onTrimMemory`).

### Đợt **`qa-77`** (`77` / `2.9.0.11`) — **ĐÃ LÀM**
- `ShiroiKuma f1bd799` + `1cefa34` (5 màu nhấn Android Auto + picker), `joseo:core 3b2f163` (`OwnVolume` Desktop + công tắc), `joseo:core 05ce8ca` (`missingTracks` list), `baotrq/core ebd645d` (`gemini-2.5-flash`), `baotrq/core 74fa662` (chặn seek live stream), `Muzix 1e4c09a` (xóa spinner treo khi pause).

### Đợt **`qa-78`** (`78` / `2.9.0.12`) — **ĐÃ LÀM**
- `Muzix 24c4247` + `ca9e337` (tab **Trên máy** Android/Desktop), `baotrq/core 9ad0431` (`YouLyPlus`), `joseo:main 29a4b55` (`FlowMoodShelf`), `Muzix 2d27afd` (`Bass Mono < 120 Hz`), `Muzix 9140663`/`1a48536` (`CanvasStillCache`), `Muzix 1381778` (`isFiniteQueueSource`), `baotrq/core 53ad6d7` (`MusicVideoMatch`), `baotrq/core cdb6cd2` (Android Auto `RECENT`), `joseo:core cb4ef95` (`markLiked`), `ShiroiKuma 77d946c` (Reset appearance + `SettingsProfileCodec`), `Muzix b2a09e4`/`6607ab0` (`MAX_CONTINUATION_PAGES` + `canonicalizeLikedPlaylistId`).

### Nguyên tắc bảo vệ dự án (từ kiểm toán)
- **Tuyệt đối KHÔNG merge nguyên nhánh** từ bất kỳ fork nào (nhiều repo còn dùng Compose Desktop cũ, brand riêng, hoặc cloud ngoài).
- Giữ nguyên **GPL-3.0 headers & attribution** (*"Based on SimpMusic by maxrave-dev"*, kèm ghi nhận rõ từng commit tham khảo từ `baotrq`, `jpcmpc123`, `ShiroiKuma0`, `SrCapuchino`, `cuong-tran`, `david007co`).
- Áp dụng quy trình **tag trước rebase + test trước push** học từ `Musikku` (`b3b63da`, `a920bff`) và `ShiroiKuma` (`b5c12ed`).

---

## 8. Kết quả thực thi trong bản **`qa-74`** (`74` / `2.9.0.8`)

**Core commit:** `c5a0ef42b332228b117db05116491be1e287049a` (`AnhNgoo/core`, `personal/release-candidate`)  
**Unit test:** **403/403 PASS** (`kotlinYtmusicScraper` 30/30, `media-jvm` 13/13, `data` 165/165, `media3` 36/36, `composeApp` 144/144, `androidApp` 15/15; `0 fail`, `0 err`, `0 skip`).

### Đã tích hợp & kiểm thử thật trong `qa-74`
- **Mix `POST 401` (Giai đoạn 1 #0):** sửa `parseCookieString()` (tách `;`, trim, `limit=2`, bỏ mục lỗi + unit test trong `SapisidAuthTest`), bật `isUsingReferer = useLogin` ở `Ytmusic.browse()`, hiển thị lỗi tiếng Việt thân thiện khi gặp `401`/`UNAUTHENTICATED` trong `LibraryViewModel.getYouTubeMixedForYou()`, sửa brand leak `SimpMusic` -> `AG Player` ở `youtube_session_expired_message` và `quick_add_not_set`.
- **Queue *"Đã phát trước đó"* (Giai đoạn 1 #1):** thêm `QueueData.Data.previousAt()` + mục thu gọn mặc định trong `QueueList.kt` + chuỗi VI/EN `previously_played_in_queue` + `QueueListHistoryTest.kt`.
- **`joseo:core 93d0e74` + `b37c589`:** atomic `_controlState.update`, retry `loadRelated` tối đa 3 lần (`RELATED_TRIES = 3`, `RELATED_WAIT_MS = 3_000L`), và radio luôn được tiếp tục nối bài ở `loadMoreNearTheEnd()`.
- **`baotrq/core f37774b`:** chia sẻ `musicDatabaseManualMigrations()` (`5->6`, `10->11`, `12->13`) cho cả Android, JVM/Desktop và iOS + `MusicDatabaseMigrationsTest.kt`.
- **`joseo:core b3f1ee3`:** thêm `EvenVolume.kt` (chuẩn hóa âm lượng Desktop theo `loudnessDb` qua `volume-gain` riêng từng handle mpv) + `EvenVolumeTest.kt`.
- **`cuong-tran/simpmusic_core 5207bdc`:** xóa file cũ trước mọi lần tải (kể cả `attempt 0`) trong `Ytmusic.singleThreadedDownload()`.
- **`ShiroiKuma core 06ffd6d` + `f1bd799`:** Việt hóa nốt 3 chuỗi Android Auto còn thiếu (`car_search_hint`, `car_no_results`, `car_nothing_to_show`) trên `LibraryTabCarScreen`, `MediaListCarScreen`, `SearchCarScreen` + thêm `AgCarColors.kt`.
- **`joseo ff32be9`:** thêm `ScreenClock.kt` (`atScreenPace`) và hạ `AudioPlayingIndicator` về 25 fps stepped loop (giảm tải GPU/pin 120 Hz). *(Đã xác minh `UIExt.titleMarquee` có sẵn `minOf(iterations, MarqueeDefaults.Iterations)`.)*
- **`Muzix 28e0407`:** `DeviceVolumeController.android.kt` tạm dừng polling âm lượng khi `ON_STOP` qua `repeatOnLifecycle(Lifecycle.State.STARTED)`.
- **`ShiroiKuma 33b4202`:** `OfflineErrorState.kt` dùng `LocalContentColor.current` cho nút Retry.
- **`SimpMusic Tasker c990950`:** thêm `PlaylistIntent.kt` (`ACTION_OPEN_PLAYLIST`, `playlist_name`, `request_id` chống lặp) + `PlaylistIntentTest.kt`, nối vào `MainActivity.kt` qua `dispatchVoiceSearch`.

### Đã xác minh có sẵn trong codebase gốc (`AG-Player 2.9.0`)
- `baotrq/core 91672c9` (`removePairSongFromLocalPlaylist`), `302a20b` (`shufflePlaylist(firstRowId: Int)`), `ba10255` (`applyAppNetwork` dynamic proxy selector).
- `UIExt.kt` (`minOf(iterations, MarqueeDefaults.Iterations)`), `CrossfadeEffects.kt` (dual cover crossfade), `smartDownloads` (Wi-Fi only + 25/50/100 + eviction).

### Hoãn / N/A trung thực (không ghép ẩu gây regression)
- `joseo:core 78de57f` / `87e1dcb`: phiên bản PipePipe hiện tại trong `core` không expose `NewPipe.setYoutubePlayerClient`.
- `baotrq/core 9854388` (`PlaylistImportRepositoryImpl`): codebase hiện dùng `ImportRepositoryImpl.kt` (không có `PlaylistImportRepositoryImpl.kt` matching flow tương ứng).
- `baotrq/project-2b db61378` (Settings search 36 file do cấu trúc trang tách riêng của Nhạc Nhẽo), `joseo:core da379cf` (`StandIns`), `4dc7b25` (`UpcomingLinks`), `Muzix 2d27afd`/`2003aa5` (Float32 Vicanek EQ), `Muzix 24c4247` (On device audio tab), `baotrq/core 53ad6d7` (matched music videos), `ShiroiKuma 1cefa34` (tùy biến sâu theme): hoãn để giữ phạm vi bản build `qa-74` ổn định và sạch regression.

---

## 9. Hoàn thiện nối dây & bổ sung P2 trong bản **`qa-75`** (`75` / `2.9.0.9`)

**Core commit:** `db0d22065d49197a60a6136916a2c81afea36944` (`AnhNgoo/core`, `personal/release-candidate`)  
**Unit test:** **405/405 PASS** (`kotlinYtmusicScraper` 32/32, `media-jvm` 13/13, `data` 165/165, `media3` 36/36, `composeApp` 144/144, `androidApp` 15/15; `0 fail`, `0 err`, `0 skip`).

- **`AgCarColors.Accent`** đã gắn vào `searchFab()` trong `LibraryTabCarScreen.kt`.
- **`ScreenClock.atScreenPace()`** đã gắn vào `MiniPlayer.kt` (giảm recomposition xuống ~4 Hz thay vì 20 Hz).
- **`EvenVolume.apply()`** đã gắn thêm vào cả đường tạo **secondary crossfade player** và **precache player** trong `MpvPlayerAdapter.kt`.
- **`AppleMusicQueueView.kt`** dùng chung `QueueList(...)` nên đã tự động có mục thu gọn *"Đã phát trước đó"*.
- **`baotrq/core b38a14b`:** bổ sung `languageCode` trong `YouTubeInitialPage.CaptionTrack`, `selectCaptionTrack()` (ưu tiên transcript người viết theo ngôn ngữ hát từ track ASR, bỏ dịch thừa khi đã khớp ngôn ngữ) + `CaptionTrackSelectionTest.kt`.
- **`baotrq/core 929d42a` (session gate):** `PlaylistRepositoryImpl.getMixedForYou()` nạp sẵn `cookie` / `authUser` / `pageId` nếu `loggedIn == TRUE` và `youTube.cookie` còn trống (tránh race `401` khi mở app lạnh).
- **`PlaylistIntent.kt`:** lưu bền `seen_playlist_request_ids` bằng `SharedPreferences` (chống phát lặp sau khi app bị đóng).

---

## 10. Hoàn thiện các hạng mục P1/P2 thực chất còn thiếu trong bản **`qa-76`** (`76` / `2.9.0.10`)

**Unit test:** **416/416 PASS** (`kotlinYtmusicScraper` 32/32, `media-jvm` 13/13, `data` 173/173, `media3` 39/39, `composeApp` 144/144, `androidApp` 15/15; `0 fail`, `0 err`, `0 skip`).

### Đã tích hợp & kiểm thử thật trong `qa-76`
- **`baotrq/core 9854388` + `joseo:core 6110fa1` (Playlist import reliability):**
  - Thêm tham số tùy chọn `setLogin: Boolean = true` vào `Ytmusic.search(...)` và `YouTube.search(...)`.
  - `SongFinder.find(..., signedOutFirst = false)` hỗ trợ tìm **signed-out trước**, chỉ fallback sang **signed-in** khi không khớp hoặc gặp lỗi (tránh cá nhân hóa tài khoản ẩn bài gốc).
  - `ImportRepositoryImpl.importLinkFile()` dùng `signedOutFirst = true` và thêm nhịp nghỉ `IMPORT_CHUNK_PACE_MS = 120L` giữa các batch tìm kiếm để tránh YouTube rate-limit.
  - Unit test: `SongFinderTest.kt` (4 tests).
- **`joseo:core da379cf` (`StandIns` — tìm bản thay thế khi bài gốc lỗi/gỡ):**
  - Thêm `StandIns.kt` (KMP-safe với `Mutex` + `LinkedHashMap` giới hạn `maxEntries = 128`, negative cache cooldown 5 phút, từ chối tự map vào chính `videoId` gốc).
  - Nối vào `StreamRepositoryImpl.getStream()` cho đường phát audio (`!isVideo && !isDownloading && !muxed`): khi `youTube.player(videoId)` thất bại và bài có metadata trong Room DB, tự tìm bản thay thế chặt chẽ bằng `SongFinder` (`byArtist = true`, `signedOutFirst = true`, dung sai ±3s) và phát mượt mà không đổi ID trong queue/playlist.
  - Unit test: `StandInsTest.kt` (4 tests).
- **`Muzix 99199f3` (Giữ trạng thái ducking Android Auto qua đổi bài & crossfade):**
  - Sửa bug thật trong `CrossfadeExoPlayerAdapter.kt`: thêm `@Volatile private var isDucked = false` và hàm thuần `duckedVolume(...)`, áp dụng ở tất cả các vị trí gán âm lượng (`volume` setter, `playAtIndex`, `abortCrossfade`, `finalizeCrossfade`, và từng bước trong `performCrossfade`). Trước đây đổi bài hoặc crossfade lúc Google Maps đang dẫn đường khiến nhạc bật vọt về 100%.
  - Unit test: `DuckingVolumeTest.kt` (3 tests).
- **`Muzix 9d137d2` (Loại bỏ nháy đen khi mở/resume Video/Canvas):**
  - Thay lớp phủ đen đặc `Color.Black` ở cả 2 nhánh `cropToBounds` và `else` trong `MediaPlayerView.kt` bằng `graphicsLayer { alpha = if (presentationState.coverSurface) 0f else 1f }` trên `PlayerSurface`, giữ ảnh bìa hiển thị mượt cho tới frame video đầu tiên.
- **`Muzix 2c3908d` (Coil `onTrimMemory`):**
  - Thêm `onTrimMemory(level)` trong `SimpMusicApplication.kt`, giải phóng `memoryCache` của Coil khi thiếu RAM (`RUNNING_LOW`, `RUNNING_CRITICAL`, `BACKGROUND` trở lên; giữ lại khi chỉ `UI_HIDDEN` để quay lại từ Google Maps vẫn tức thì).

### Đã kiểm tra mã nguồn và xác nhận ĐÃ CÓ sẵn (cập nhật lại trạng thái từ mục 1–6)
- **`baotrq/project-2b db61378` (Tìm kiếm xuyên Settings & công tắc tắt marquee):** đã có sẵn (`LocalSettingSearch`, `searchKey`, `SearchTextField`, `SettingSearchKeyTest.kt`, `scrollLongText` / `setTitleMarquee` trong `SettingScreen.kt`).
- **`joseo:core 4dc7b25` (`UpcomingLinks`):** đã có cơ chế precache `maxPrecacheCount = 2` trên cả Desktop (`MpvPlayerAdapter.precachedPlayers`) và Android (`CrossfadeExoPlayerAdapter`).
- **Xóa cache hỏng & retry 403:** cả `MpvPlayerAdapter.kt` lẫn `CrossfadeExoPlayerAdapter.kt` đều đã gọi `streamRepository.invalidateFormat(...)` với `maxRetryCount = 2`.
- **Chống lặp phân trang (`seenContinuations`):** đã có sẵn trong `PlaylistRepositoryImpl.kt` (`getMixedForYou`) và `LocalPlaylistRepositoryImpl.kt`.

### Các mục còn lại (không ghép vào đợt này để giữ kiến trúc sạch & an toàn)
- **`joseo:core 78de57f` / `87e1dcb`:** PipePipe jar hiện tại không expose `setYoutubePlayerClient`.
- **`joseo:core 3b2f163` (`OwnVolume`):** **ĐÃ LÀM ở `qa-77`** (mặc định vẫn giữ `ao-volume` để không trễ buffer, kèm công tắc opt-in trong Desktop Settings).
- **P3 kiến trúc riêng quá lớn (nên tách thành dự án riêng nếu thật sự cần):** `Muzix 2d27afd`/`2003aa5` (Float32 Vicanek 10-band EQ / BS2B DSP), `Muzix 24c4247`/`ca9e337` (tab phát file âm thanh trên thiết bị), `baotrq/core 53ad6d7`/`b8c9cda` (matched music videos), `ShiroiKuma 1cefa34` (bộ tùy biến font/màu/bo góc + export/import sâu), `baotrq/project-2b 3afdb00` (viết lại >2.000 dòng 5 màn hình Library/Playlist/Album).

---

## 11. Tích hợp tiếp các tính năng tùy biến xe, `OwnVolume`, danh sách bài import thiếu & sửa lỗi AI/Live/Pause trong bản **`qa-77`** (`77` / `2.9.0.11`)

**Unit test:** **426/426 PASS** (`aiService` 5/5, `kotlinYtmusicScraper` 32/32, `media-jvm` 16/16, `data` 173/173, `media3` 41/41, `composeApp` 144/144, `androidApp` 15/15; `0 fail`, `0 err`, `0 skip`).

### Đã tích hợp & kiểm thử thật trong `qa-77`
- **`baotrq/core ebd645d` (AI translation default model):** nâng cấp model mặc định cho Gemini trong `AiService.kt` từ `gemini-2.0-flash` → **`gemini-2.5-flash`**. *(Đã xác minh `listModels()` động đã có sẵn trong `AiService.kt:129`.)*
- **`baotrq/core 74fa662` (Chặn seek trên live stream):** thêm guard `if (isCurrentTrackLive()) return` cho `seekBack()` và `seekForward()` trong `CrossfadeExoPlayerAdapter.kt`.
- **`Muzix 1e4c09a` (Xóa spinner treo khi pause):** phát thêm `onIsLoadingChanged(false)` ở `InternalState.PAUSED` và `InternalState.READY` (khi `!internalPlayWhenReady`) trong `CrossfadeExoPlayerAdapter.kt`.
- **`joseo:core 05ce8ca` (Báo chi tiết bài không tìm thấy khi import link):** thêm `missingTracks: List<String>` (tối đa 100 nhãn `"Title — Artist"`) vào `ImportResult` / `ImportRepositoryImpl.importLinkFile()` và hiển thị danh sách cuộn ngay trong hộp thoại `ImportProgress.Success` ở `SettingScreen.kt` (chuỗi EN/VI `import_result_missing_list`).
- **`joseo:core 3b2f163` (`OwnVolume` — âm lượng riêng Windows/Desktop):**
  - Thêm `DesktopAudioPrefs.OWN_VOLUME = "desktop_own_volume"`, hàm thuần `mpvVolumeTargets(...)` và `setOwnVolume(enabled)` trong `MpvPlayer.kt` (khi bật, `ao-volume = null` để không đụng Windows Volume Mixer).
  - Nối `MpvPlayerAdapter.kt` theo dõi `DesktopAudioPrefs.OWN_VOLUME`, áp dụng cho cả handle đang chạy lẫn handle mới tạo.
  - Thêm công tắc **"Âm lượng riêng trong ứng dụng"** (`SettingsViewModel.ownVolume` / `setOwnVolume`, `SettingScreen.kt` nhóm `playback` trên `Platform.Desktop`, chuỗi EN/VI).
  - Unit test: `OwnVolumeTest.kt` (3 tests).
- **`ShiroiKuma f1bd799` + `1cefa34` (Tùy biến màu nhấn màn hình Android Auto / Xforce):**
  - Mở rộng `CarPrefs.kt` với `ACCENT_THEME` và `CarAccentTheme` (5 chủ đề độ tương phản cao: `cyan`, `red`, `amber`, `emerald`, `violet`).
  - Mở rộng `AgCarColors.kt` (`accentColors` / `accentFor`) cung cấp cặp màu sáng/tối riêng cho từng chủ đề.
  - `LibraryTabCarScreen.kt` theo dõi `CarPrefs.ACCENT_THEME` trực tiếp và đổi màu nút tìm kiếm theo lựa chọn.
  - Thêm hàng **"Màu nhấn màn hình xe"** (`PickerDialog`) trong `AndroidAutoScreen.kt` + `AndroidAutoViewModel.kt` (chuỗi EN/VI).
  - Unit test: `AgCarColorsTest.kt` (2 tests).

### Đã kiểm tra thêm và xác nhận ĐÃ CÓ sẵn trong `AG-Player`
- **Tùy biến giao diện app (ShiroiKuma):** `LIQUID_GLASS_TINT_KEY`, `SYSTEM_FONT_KEY`, `TEXT_SIZE_KEY`, `TITLE_MARQUEE_KEY` đã có sẵn trong `SettingsViewModel.kt`.
- **Nguồn lời bài hát (`SimpMusicLyricsClient.kt`):** đã có 6 nguồn (`SimpMusic`, `BetterLyrics`, `LRCLIB`, `LrcRed`, `KuGou`, `NetEase`).
- **Offline artwork cache (`Muzix 8364467`):** đã có `NetworkFirstInterceptor.kt` (TTL 24h + stale fallback + staged promote + `512 MB` `DiskCache`).
- **Hiệu ứng âm thanh DSP (`Muzix 2d27afd`):** đã có `EqualizerAudioProcessor`, `StereoEffectsAudioProcessor` (Crossfeed, Night mode, Chorus/Flanger, Distortion, Mono/Balance), `EightDAudioProcessor`, `ConvolutionReverbAudioProcessor`, `EchoAudioProcessor`.
- **Android Auto search playback (`baotrq/core 6a3001c`):** đã có guard đầy đủ trong `CarUiExt.kt` (`playViaBrowser`).

### Mục lớn đã chuyển sang thực thi ở `qa-78` (xem Mục 12 bên dưới)
- **`Muzix 24c4247` + `ca9e337`:** tab **Nhạc trên thiết bị (On-device audio)** dùng `MediaStore.Audio.Media` (`READ_MEDIA_AUDIO` đã khai báo sẵn trong `AndroidManifest.xml`).
- **`baotrq/core 53ad6d7` / `b8c9cda`:** Matched music videos (khớp MV bằng âm thanh).
- **`joseo:main 29a4b55`:** trang chủ Flow moods & mixes.
- **`baotrq/core 9ad0431` (phần còn lại):** provider lyrics YouLyPlus / Unison.

---

## 12. Bản tổng hợp hoàn tất toàn bộ Fork Audit — **`qa-78`** (`78` / `2.9.0.12`)

**Unit test:** **638/638 PASS** (`domain` 145/145, `lyricsService` 62/62, `aiService` 5/5, `kotlinYtmusicScraper` 32/32, `media-jvm` 16/16, `data` 176/176, `media3` 41/41, `composeApp` 146/146, `androidApp` 15/15; `0 fail`, `0 err`, `0 skip`).

### Toàn bộ tính năng lớn đã tích hợp dứt điểm trong `qa-78`
1. **`Muzix 24c4247` + `ca9e337` — Nhạc trên thiết bị (On-device audio):**
   - `DeviceAudio.kt` (`DEVICE_AUDIO_PREFIX`, `DeviceAudioTrack`, `isDeviceAudioId`, `deviceAudioUri`).
   - `DeviceAudio.android.kt` (quét `MediaStore.Audio.Media.EXTERNAL_CONTENT_URI` + albumart URI), `DeviceAudio.jvm.kt` (quét `~/Music` tối đa 2.000 file `.mp3/.flac/.wav/.m4a/.ogg/.aac/.opus`), `DeviceAudio.ios.kt`.
   - Tab **`DEVICE_AUDIO` ("Trên máy")** trong `LibraryScreen.kt` + `DeviceAudioTab.kt` (tìm kiếm, làm mới, phát trực tiếp qua queue).
   - `MergingMediaSourceFactory.kt` & `MpvPlayerAdapter.kt` phát trực tiếp URI/đường dẫn cục bộ, bỏ qua YouTube extraction hoàn toàn.
2. **`baotrq/core 9ad0431` — Provider lời bài hát `YouLyPlus`:**
   - Thêm `LyricsSource.YOULYPLUS` / `LyricsProvider.YOULYPLUS`, `YouLyPlusParser.kt`, `SimpMusicLyrics.searchYouLyPlus()`, `LyricsSourceSearch.youLyPlus()`, `SimpMusicLyricsClient.findYouLyPlusLyrics()`.
   - Nối đầy đủ vào `LyricsCanvasRepositoryImpl`, `LyricsSourcesSheet`, `SharedViewModel`, `NowPlayingContentSpotify`, `NowPlayingExpressiveCards`, `AppleMusicLyricsView` + `YouLyPlusParserTest.kt` + cập nhật `LyricsSourceOrderTest.kt`.
3. **`joseo:main 29a4b55` — `FlowMoodShelf` trên trang chủ (`HomeScreen.kt`):**
   - Hàng chọn nhanh **Dòng chảy tâm trạng** (`Tập trung`, `Thư giãn`, `Lái xe`, `Tập luyện`, `Tiệc tùng`, `Đi ngủ`) nối thẳng vào `HOME_PARAMS_*` thật của YouTube Music (EN/VI).
4. **`Muzix 2d27afd` + `2003aa5` — Bass Mono DSP (`< 120 Hz`):**
   - Thêm `OutputMix.bassMono` và bộ lọc 1-pole LPF/HPF Mid-Side split trong `StereoEffectKernel` (`ToneKernels.kt`) gom bass `< 120 Hz` về tâm cho loa ô tô mà vẫn giữ nguyên dải trung/cao stereo rộng + kiểm thử tín hiệu sin `40 Hz` vs `5000 Hz` trong `Qa78DomainFeaturesTest.kt`.
5. **`Muzix 9140663` + `1a48536` — `CanvasStillCache` (LRU 32 ảnh bìa Frame-1):**
   - Thêm `CanvasStillCache.kt` (KMP-safe với `Mutex` + `LinkedHashMap`), nối vào `LyricsCanvasRepositoryImpl.getAMAnimatedArtwork()` + kiểm thử LRU trong `Qa78DomainFeaturesTest.kt`.
6. **`Muzix 1381778` — Chính sách hàng đợi hữu hạn (`QueueRules.isFiniteQueueSource`):**
   - Bảo vệ các nguồn `DEVICE_AUDIO`, `LOCAL_PLAYLIST`, `DOWNLOADED`, `PODCAST` và URI `device_audio:` không tự ý nối radio online + test trong `Qa78DomainFeaturesTest.kt`.
7. **`baotrq/core 53ad6d7` / `a0a3605` — Matcher MV chính thức (`MusicVideoMatch.kt`):**
   - `pickMatchingMusicVideo()` lọc bỏ lyric/audio-only/karaoke/cover/nightcore/8D, dung sai ±5s, ưu tiên bản `Official Video` + `MusicVideoMatchTest.kt`.
8. **`baotrq/core cdb6cd2` — Mục `Vừa phát` (Recently played) offline trên Android Auto:**
   - Thêm nút browse `RECENT` trong `SimpleMediaSessionCallback.kt` đọc trực tiếp Room DB (hoạt động cả khi mất sóng trong hầm) + chuỗi EN/VI `car_recently_played`.
9. **`joseo:core cb4ef95` — Nhập playlist trực tiếp vào Yêu thích (`markLiked`):**
   - Thêm `markLiked: Boolean = false` trong `ImportRepository`, `ImportRepositoryImpl`, `ImportViewModel`, và công tắc **"Thêm vào Yêu thích khi nhập"** trong `SettingScreen.kt` (EN/VI).
10. **`ShiroiKuma 1cefa34` + `af2f5a1` + `77d946c` — Reset giao diện + Profile Codec JSON:**
    - Thêm `SettingsProfileCodec.kt` xuất/nhập JSON các thiết lập giao diện/xe an toàn (không chứa cookie/token/mật khẩu) + `SettingsProfileCodecTest.kt`.
    - Thêm `SettingsViewModel.resetAppearanceToDefault()` và nút **"Khôi phục giao diện mặc định"** trong `SettingScreen.kt` (EN/VI).
11. **`Muzix b2a09e4` + `6607ab0` — Giới hạn số trang continuation & chuẩn hóa alias `VLLM`/`LM`:**
    - Thêm `MAX_CONTINUATION_PAGES = 100` và `canonicalizeLikedPlaylistId()` trong `PlaylistRepositoryImpl.kt` + test trong `MusicVideoMatchTest.kt`.
12. **Xác nhận hoàn tất các mục kiểm tra còn lại:**
    - `Muzix 3e0f70d` (GPU Liquid Glass): `LibraryScreen.kt` đã dùng `rememberBackdrop` / `layerBackdrop` làm sibling tránh vòng lặp shader.
    - `cuong-tran/simpmusic_core c50e8f8` (banner thông báo upstream): đã xác nhận không còn popup quảng bá/banner từ upstream SimpMusic.

### Bảng chốt trạng thái toàn bộ các mục LOẠI TRỪ / KHÔNG ÁP DỤNG (100% có lý do kỹ thuật rõ ràng)
| Nguồn / Commit | Trạng thái cuối | Lý do |
| --- | --- | --- |
| `baotrq/core 8080c38` -> `d5ae82e`, `a4e7c59` -> `a15fd60`, `joseo:core dbbed27` -> `5ed0673` | **LOẠI TRỪ** | Đã bị chính tác giả fork revert do gây regression phát nhạc / AutoMix |
| `baotrq/core c8af70a..7b183a9`, `baotrq/project-2b f1abc1a/8f55fb9/8958cb6`, `Muzix f1c361f..8790c59` | **KHÔNG ÁP DỤNG** | Code iOS/AVPlayer hoặc Compose Desktop cũ; AG Player dùng Android + Rust/GPUI + MSIX |
| `joseo:core 8de6af2/172d641/620ec23`, `joseo:main 60193d4` | **LOẠI TRỪ** | Phụ thuộc cloud Firebase ngoài; AG Player giữ mô hình riêng tư/local LAN |
| `baotrq/project-2b 4a3afe5..aaac845`, `ShiroiKuma c2191db..1b86adc`, `0cca61d`, `eb95ec9`, `Musikku a2ad2aa..dc264ed` | **LOẠI TRỪ** | Branding/theme riêng, ngôn ngữ Nhật hoặc car host cá nhân của tác giả fork |
| `joseo:core 78de57f` / `87e1dcb` | **KHÔNG ÁP DỤNG** | Phiên bản PipePipe jar hiện tại không expose `setYoutubePlayerClient` |
| `baotrq/project-2b 3afdb00` | **GIỮ NGUYÊN BẢN GỐC** | Viết lại >2.000 dòng 5 màn hình Library/Playlist/Album dễ gây regression diện rộng trên bản cá nhân đã ổn định |
| `baotrq/project-2b b35fd43` | **KHÔNG ÁP DỤNG** | Chỉ áp dụng cho cấu trúc stacked-tab riêng của Nhạc Nhẽo |
| `baotrq/project-2b 8188416` (Wear OS) | **HOÃN** | Chỉ cần khi người dùng sở hữu đồng hồ Wear OS |

---

## 13. Hoàn thiện Windows Rust UI Parity & chốt nền **`2.9.0` final (`qa-79` → `qa-80`)**

- **`qa-79` (`79` / `2.9.0.13`, App `911ab31c`, Core `3d99081b`):** sửa map lỗi Mix `POST 401` trên `desktopServer` (`BrowseRoutes.kt` + `BrowseRoutesTest.kt`), đưa `OWN_VOLUME`, `IMPORT_MARK_LIKED`, `missingTracks` và `POST /settings/reset-appearance` vào `desktopRust` + `desktopServer`.
- **`qa-80` (`80` / `2.9.0.14` — bản chốt `2.9.0` trước `3.0.0`):** hoàn tất toàn bộ parity giao diện **Windows Rust/GPUI** + **`core`**:
  - **Nhạc trên thiết bị (`~/Music`):** thêm tab `DeviceAudio` (`desktopRust/src/ui/pages/library/device_audio.rs`, `DeviceAudioLibrary.kt`, `GET /library/device-audio`, `POST /library/device-audio/play` + `DeviceAudioLibraryTest.kt`).
  - **Bass Mono `< 120 Hz` DSP trên Desktop:** nối `output_bass_mono` từ `ToneEffects.kt` và `SettingsAudio.kt`/`SettingsTable.kt` vào chuỗi FFmpeg/mpv `outputMixGraph()` (`MpvEffectGraphs.kt` + `ToneGraphsTest.kt`) và công tắc trong `desktopRust/src/ui/pages/settings/effects.rs`.
  - **Nguồn lời `YouLyPlus` trên Desktop:** bổ sung `youlyplus` vào `desktopRust/src/models/lyrics.rs`, `ui/lyrics/credit.rs`, `ui/pages/settings/lyrics.rs` và tests.
  - **Hồ sơ giao diện JSON (`AppearanceProfile`) trên Desktop:** sao chép / khôi phục từ clipboard với kiểm tra schema nghiêm ngặt (chỉ ghi các khóa được hỗ trợ, không chứa token) trong `desktopRust/src/ui/pages/settings/interface.rs`.
  - **Phát MV chính thức & backport chọn nhiều bài (`ca3d9206`):** `GET /search/matching-video`, hành động `menu-matching-video` (`desktopRust/src/ui/menus/song.rs`), `POST /menu/songs` (`playlists.rs`, `selected.rs`, `Menus.kt`, `MenuRoutes.kt`).
  - **Dọn phiên phát khi đóng player:** chuyển `PlaybackSessionCleanup.kt` sang `core/domain` dùng chung cho `SharedViewModel.kt` và `desktopServer/PlayerBridge.kt` (hết tự khôi phục hàng đợi cũ sau khi đóng trình phát), đồng thời nối `QueueRules.isFiniteQueueSource()` vào cả 3 handler (`Android`, `JVM`, `iOS`).
  - **Contract Kotlin ↔ Rust:** thêm `Track` vào `WireTest.kt` (`ofCore`) và `contract.rs`, thêm `DeviceAudioPlayDto` vào `wire.json`, sửa parser `DesktopAudioPrefs.OWN_VOLUME` trong `models/settings.rs`.
  - **Kiểm thử:** Kotlin **558 tests** (`557 PASS`, `1 skip`, `0 fail`, `0 err`) + Rust **454/454 PASS**.
- **Chuẩn bị tích hợp `3.0.0`:** xem [AG-PLAYER-3.0.0-HANDOFF.md](AG-PLAYER-3.0.0-HANDOFF.md) (tính đến `2026-12-31`, upstream `v2.9.0` = `c2162d54`, `dev` = `ca3d9206`, chưa có tag `3.0.0`).






