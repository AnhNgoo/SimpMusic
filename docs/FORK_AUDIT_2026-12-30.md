# Kiểm Toán Toàn Diện 6 Fork Cộng Đồng SimpMusic cho AG Player

**Ngày kiểm toán:** `2026-12-30`  
**Baseline AG Player hiện tại:** App `cce66fe72a22181e18277f24666df1d149b51a34` · Core `de2918fc85e95996921192e822c4583a2af34885` (`qa-73`: Android `2.9.0 (73)` / Windows `2.9.0.7`)  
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
> - **ĐÃ CÓ** — tính năng/bản vá đã tồn tại sẵn trong `AG-Player` (`cce66fe7` / `core de2918f`).
> - **ĐÃ PORT** — đã tích hợp có chọn lọc từ fork hoặc upstream PR tương ứng.
> - **NÊN TÍCH HỢP (P1/P2)** — chưa có, giá trị rõ ràng, rủi ro thấp/trung bình.
> - **CÂN NHẮC (P3)** — ý tưởng tốt nhưng diff lớn, cần đánh giá thêm hoặc chỉ hữu ích trong trường hợp cụ thể.
> - **KHÔNG NÊN LẤY** — đã bị revert, phụ thuộc dịch vụ cloud ngoài, hoặc thuộc nền tảng/brand không áp dụng (iOS, Mac, Compose Desktop cũ, LED, branding riêng).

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
- **Đề xuất cải thiện trực tiếp (P1 — rất nên làm):**
  - Thêm mục **thu gọn mặc định** *"Đã phát trước đó"* (`Previously played`) ở đầu `QueueList` / `AppleMusicQueueView`, đọc `data.listTracks.take(current.coerceAtLeast(0))` (không xóa hẳn khỏi góc nhìn người dùng).
  - Bấm vào bài đã phát -> phát lại đúng dòng đó trong queue (`playFromQueue`) mà không phá tính năng kéo-thả/xóa của `upcoming`.
  - Đồng bộ nhãn tiếng Việt/Anh (`previously_played`).
  - *Kết hợp thêm sửa lỗi từ Joseo `93d0e74` và `b37c589` bên dưới để hàng đợi không bao giờ bị hụt bài!*

---

## 1. Nhạc Nhẽo (`baotrq/project-2b` + `baotrq/core`)

Tổng quan: `baotrq/core` đang **59 commit ahead / 20 behind** `maxrave-dev/core` (`multiplatform`). Đã rà toàn bộ 126 commit `baotrq` trên `project-2b` và 38 commit `baotrq` trên `core`.

### 1.1. `baotrq/core`

| Mã commit | Ngày | Chức năng của commit | Lý do cần tích hợp | Trạng thái AG Player |
| --- | --- | --- | --- | --- |
| `9854388` | 2026-12-27 | `PlaylistImportRepositoryImpl.kt` (+34/-16): **tìm bài hát khi import playlist ở chế độ signed-out trước**, sau đó mới fallback signed-in | Tránh lỗi cá nhân hóa YouTube ẩn bài gốc (vd: 7/27 bài khớp khi đăng nhập -> khớp đủ khi chưa đăng nhập) | **NÊN TÍCH HỢP (P1)** — chưa có |
| `91672c9` | 2026-11-26 | `DatabaseDao.kt`, `LocalPlaylistRepositoryImpl.kt`: **xóa đúng 1 bản sao được bấm** khi 1 bài xuất hiện trùng trong local playlist & YouTube entry | Hiện xóa dễ mất nhầm tất cả hoặc sai dòng trùng | **NÊN TÍCH HỢP (P1)** — chưa có |
| `302a20b` | 2026-11-26 | `MediaServiceHandlerImpl.kt`, `DatabaseDao.kt`, `LocalPlaylistRepositoryImpl.kt`: **shuffle local playlist trên toàn bộ các dòng** | Đảm bảo phát ngẫu nhiên thật cả playlist dài thay vì chỉ xáo trộn phần đầu | **NÊN TÍCH HỢP (P1)** — chưa có |
| `f37774b` | 2026-11-13 | `MusicDatabaseMigrations.kt` (+130), `MusicDatabaseMigrationPathTest.kt` (+49): **đăng ký manual Room migrations trên mọi platform (không chỉ Android)** | Chống lỗi Room nhảy tham lam (greedy hop) gây dead-end mất DB khi nâng cấp từ bản cũ trên Desktop/JVM | **NÊN TÍCH HỢP (P2)** — `MusicDatabaseMigrations` chưa có |
| `ba10255` | 2026-11-13 | `PlayerProxySelector.kt` (+71), `Media3ServiceModule.kt`: **proxy selector động cho OkHttp của Media3**, bật/tắt proxy không cần restart app | Tiện lợi nếu dùng proxy/VPN cục bộ trên Android | **CÂN NHẮC (P3)** — chưa có |
| `b38a14b` | 2026-11-25 | `YouTubeCaptionTrack.kt`, `YouTube.kt`: **chọn YouTube transcript riêng từng bài, mặc định theo ngôn ngữ hát** | YouTube trả caption theo thứ tự ngẫu nhiên, hay bị chọn nhầm bản dịch tiếng Anh | **NÊN TÍCH HỢP (P2)** — chưa có |
| `929d42a` | 2026-10-17 | 25 file: **session gating khi mở app mạng yếu (`YouTubeSession`)**, Car mode player/downloads, download fixes | Tránh 4 request Home chạy đua trước khi cookie/locale sẵn sàng trên mạng 4G/xe yếu | **CÂN NHẮC (P2)** — cần tách riêng hunk `YouTubeSession` (không lấy phần trùng) |
| `cdb6cd2` | 2026-11-02 | Giữ query `recent songs` cho Recently played, Search và Car mode | Hỗ trợ duyệt nhanh bài vừa nghe trên xe | **CÂN NHẮC (P2)** — kiểm tra trùng với query hiện có trước khi port |
| `6a3001c` | 2026-11-09 | `fix(auto)`: phát ngay kết quả tìm kiếm được bấm và giữ player khi media list rỗng | Cải thiện độ ổn định Android Auto | **CẦN ĐỐI CHIẾU** — upstream `0ff232e` đã sửa nhiều phần AA, cần kiểm diff trước khi port |
| `74fa662` | — | Previous restart bài đầu (trừ radio dưới Repeat All), Next/Previous bỏ qua Repeat One, không seek live stream | Hành vi nút Next/Prev chuẩn hơn trên vô-lăng xe | **CẦN ĐỐI CHIẾU** — kiểm tra handler `2.9.0` trước khi port |
| `9fd2ea4` | 2026-12-04 | `RecordingMatch.kt`: chỉ nhận lời/canvas đúng bản thu (chống remix/live) | Tránh lệch lời remix/live | **ĐÃ PORT** vào `TrackMatch.kt` (+ gấp dấu tiếng Việt, `cappella`/`acapella`/`lofi`/`version`, trừ tên nghệ sĩ) |
| `9ad0431` | 2026-12-24 | Chọn lời theo ngôn ngữ trước + thêm YouLyPlus/Unison | Ưu tiên lời đúng ngôn ngữ | **ĐÃ PORT PHẦN LANGUAGE-FIRST** (`LyricsLanguageMatch.kt`); Unison/YouLyPlus chưa lấy |
| `1cee67e` | 2026-11-14 | Word-by-word lyrics từ LRCLIB (`LyricsfileParser.kt`) | Lời từng từ từ LRCLIB | **ĐÃ CÓ** (`LyricsfileParser.kt` đã có trong `core`) |
| `bdbe27f` | 2026-11-08 | Bỏ precached player bị lỗi khi crossfade | Chống im lặng khi crossfade | **ĐÃ PORT** (`core #55`) |
| `790ea02` / `93c8a85` | 2026-12-04 | Emit lỗi `Mix for you` và shuffle Liked Music | Hết kẹt Loading màn hình Mix | **ĐÃ PORT PHẦN PARSER** (`core #63` tại `de2918f`), nhưng **Android thực tế vẫn gặp `ClientRequestException` `POST 401`** — đưa vào Giai đoạn 1 (`qa-74`) để xử lý triệt để auth/session & thông báo lỗi |
| `f068565` / `4a18690` / `5d24dfa` / `88f58c3` | 2026-11-14 | Library sync, 8D audio, precache fixes, SoundCloud waveform | Tính năng upstream 2.6.0 | **ĐÃ CÓ** từ nền `2.9.0` |
| `8080c38` -> `d5ae82e` | 2026-11-06/12 | Tải stream kiểu mới -> **đã bị revert** | Gây regression phát nhạc | **KHÔNG NÊN LẤY** |
| `a4e7c59` -> `a15fd60` | 2026-10-16 | AutoMix đổi thứ tự radio theo tempo/key -> **đã bị revert** | Không ổn định | **KHÔNG NÊN LẤY** |
| `c8af70a`..`7b183a9` | 2026-12-06..25 | Toàn bộ stack iOS/AVPlayer/iPhone | Chỉ cho iOS | **KHÔNG NÊN LẤY** |
| `53ad6d7` / `a0a3605` | 2026-12-25 | Matched music videos (khớp MV bằng âm thanh) | Lớn, chưa cần cho nghe nhạc/xe | **CÂN NHẮC (P3)** |
| `ebd645d` | 2026-12-04 | AI translation list model động, mặc định Gemini 3 Flash | Tiện nếu dùng dịch lời AI | **CÂN NHẮC (P3)** |
| `076ecd1` / `2017f4a` | 2026-10/11 | Đồng bộ cookie/đăng nhập + settings theo allowlist | Rủi ro bảo mật nếu không thiết kế cẩn thận | **CÂN NHẮC (P3)** |

### 1.2. `baotrq/project-2b`

| Mã commit | Ngày | Chức năng của commit | Lý do cần tích hợp | Trạng thái AG Player |
| --- | --- | --- | --- | --- |
| `cb48e9d` | 2026-12-27 | Đi kèm `core 9854388`: fix import Spotify/Apple Music sót bài | Đảm bảo UI + repo khớp nhau | **NÊN TÍCH HỢP (P1)** — đi kèm `core 9854388` |
| `f7a41d8` | 2026-12-04 | Đi kèm `core 91672c9` & `302a20b`: shuffle Liked Music/offline/local, xóa 1 bản sao | Đồng bộ với core fix | **NÊN TÍCH HỢP (P1)** |
| `db61378` | 2026-12-04 | **Tìm kiếm xuyên suốt mọi trang Settings** + công tắc tắt chữ chạy (marquee) | Cực tiện khi Settings nhiều trang & lái xe ít phân tâm | **NÊN TÍCH HỢP (P2)** — chưa có |
| `9f6e4a6` | 2026-12-25 | Guard skip-race lời bài hát trong `SharedViewModel.kt` | Chống row bài cũ hủy lời bài mới | **ĐÃ PORT** (`cce66fe7`) |
| `9f41f91` | 2026-12-25 | Search Top Result | Thẻ kết quả hàng đầu ở tab Tất cả | **ĐÃ PORT** (`SearchTopResult.kt` tại `cce66fe7`) |
| `3d40725` | 2026-12-24 | Lyrics language-first + provider sheet | Chọn lời theo ngôn ngữ | **ĐÃ PORT PHẦN LANGUAGE-FIRST** (`LyricsLanguageMatch.kt`); `LyricsSourcesSheet.kt` giữ nguyên bản hiện có |
| `5932421` | 2026-12-27 | Widget mới cho iOS/Mac/Android | Làm gọn widget | **ĐÃ VIỆT HÓA** 3 Glance widget hiện có (`values-vi/widget_strings.xml`); RemoteViews thay thế: chưa lấy |
| `3afdb00` | 2026-12-24 | Viết lại 5 màn hình Library/Playlist/Album/Import | UI thống nhất nhưng diff cực lớn (>2.000 dòng) | **CÂN NHẮC (P3)** — tránh regression diện rộng |
| `b35fd43` | 2026-12-27 | Fix tab Library mở Search trên điện thoại | Do cấu trúc stacked-tab riêng của Nhạc Nhẽo | **KHÔNG NÊN LẤY** (`N/A` với `AG-Player`) |
| `b8c9cda` / `8a71131` / `8c0b972` | 2026-12-25 | Video mode / live ambient / fullscreen | Tính năng video nặng, không ưu tiên trên ô tô | **CÂN NHẮC (P3)** |
| `8188416` | 2026-11-26 | Wear OS remote | Chỉ cần nếu dùng đồng hồ Wear OS | **CÂN NHẮC (P3)** |
| `f1abc1a` / `8f55fb9` / `8958cb6` | 2026-11/12 | Windows Compose / Conveyor / Temurin / setup.exe | AG Player đã chuyển sang **Rust/GPUI + MSIX** | **KHÔNG NÊN LẤY** |
| `4a3afe5` / `197ac2d` / `6e0d0a0` / `aaac845` | 2026-11/12 | Branding Nhạc Nhẽo, popup donate | Không thuộc AG Player | **KHÔNG NÊN LẤY** |

---

## 2. Muzix (`jpcmpc123/Muzix`, `main`, `v1.0.145`)

Core submodule vẫn trỏ **`maxrave-dev/core`**, nên mọi cải tiến nằm trực tiếp trong repo app (`250` commit riêng của `jpcmpc23`, phát triển cực nhanh).

| Mã commit | Ngày | Chức năng của commit | Lý do cần tích hợp | Trạng thái AG Player |
| --- | --- | --- | --- | --- |
| `28e0407` | 2026-12-29 | `v1.0.140` — **sửa pin, WakeLock, background video codec, và Wi-Fi wakeup** (`DeviceVolumeController.android.kt` + `libs.versions.toml`) | Rất giá trị cho Android phát nhạc dài trên ô tô (giảm nóng máy, hao pin và rớt Wi-Fi) | **NÊN TÍCH HỢP (P1)** — chưa có |
| `9d137d2` | 2026-12-29 | `v1.0.141` — **xóa nháy đen khi resume, trễ 1 giây và thu nhỏ ảnh khi swipe animated artwork** (`MediaPlayerView.android.kt`, `NowPlayingScreen.kt`, `NowPlayingContentAppleMusic.kt`) | Tăng độ mượt rõ rệt khi chuyển/quay lại app nghe nhạc | **NÊN TÍCH HỢP (P2)** — chưa có |
| `9140663` | 2026-12-29 | `v1.0.142` — **Spotify Canvas stills liên tục khi swipe** + overlay thu gọn kiểu Spotify | Không bị khung trắng/đen khi vuốt nhanh giữa các bài có Canvas | **CÂN NHẮC (P2)** — diff lớn ở `NowPlayingScreen.kt` (+154/-79) |
| `1a48536` | 2026-12-29 | `v1.0.139` — **RAM cache Frame-1** cho ảnh tĩnh & mesh của Apple Music animated artwork | Mở bài là có ảnh/nền tức thì | **CÂN NHẮC (P2)** — kiểm tra dung lượng RAM máy yếu |
| `2d27afd` + `2003aa5` | 2026-11-27 / 12-13 | **Pipeline âm thanh Float32 audiophile, Vicanek 10-band EQ, ReplayGain tuyến tính, BS2B crossfeed, GR meter, Bass Mono 3 chế độ** | Chất lượng âm thanh cao cấp hơn EQ mặc định khi cắm loa xe Xforce | **CÂN NHẮC (P3)** — kiến trúc DSP riêng lớn, cần test kỹ độ trễ & pin |
| `99199f3` | 2026-11-26 | **Siết AudioFocus duck recovery, đồng bộ `audioSessionId` qua transition**, chuẩn hóa âm lượng | Cực hữu ích khi dẫn đường Google Maps chen tiếng trên **Android Auto**! | **NÊN TÍCH HỢP (P1)** — chưa kiểm/port |
| `1e4c09a` | 2026-12-03 | **Giữ bài đang pause ở trạng thái ready** thay vì kẹt spinner loading | Khắc phục lỗi treo spinner sau khi tạm dừng lâu | **NÊN TÍCH HỢP (P2)** |
| `3e0f70d` + `3855e13` | 2026-12-28 | **Tối ưu GPU Liquid Glass Android** (`SharedGlassBackdrop`, Zero-FBO) | Giảm nóng máy, tụt FPS trên điện thoại tầm trung | **CÂN NHẮC (P2)** |
| `2c3908d` | 2026-12-27 | **Coil `onTrimMemory`**, bỏ extras thừa của Liked Music, ổn định playback | Giảm khả năng Android giết app khi đa nhiệm cùng Google Maps | **NÊN TÍCH HỢP (P2)** |
| `b2a09e4` + `6607ab0` | 2026-12-22/25 | **Chống lặp phân trang Liked Music** + giới hạn 60 phút + canonicalize VLLM | Chống vòng lặp vô hạn tải lại danh sách Thích | **CÂN NHẮC (P2)** — kiểm tra đã có `seenContinuations` chưa |
| `8364467` + `c7201f0` | 2026-12-19/20 | **Offline artwork persistence + cache-first playlists/albums** trên Android | Hữu ích khi mất sóng hầm/đường đèo trên xe | **NÊN TÍCH HỢP (P2)** |
| `1381778` | 2026-12-13 | Giới hạn queue hữu hạn cho downloads/device/podcasts + sửa artist/suggestions queue | Tránh queue vô hạn sai hành vi | **CÂN NHẮC (P2)** |
| `24c4247` + `ca9e337` | 2026-11-28 | Tab **On device audio** (phát file MP3/OGG/WAV/AAC trên máy) | Tốt nếu bạn có file FLAC/MP3 offline trên điện thoại | **CÂN NHẮC (P3)** |
| `1025037` | 2026-12-27 | `InAppUpdater` Range resume | Tính năng update | **ĐÃ CÓ** (updater riêng của AG Player đã có Range resume + RSA/SHA-256 + mDNS) |
| `f1c361f` / `899af18` / `c324c99` / `8790c59` | 2026-12-05/06 | Windows jpackage/MSI Compose, logo Muzix | AG Player dùng Rust/GPUI + brand riêng | **KHÔNG NÊN LẤY** |

---

## 3. ShiroiKuma Ongaku Otsu (`ShiroiKuma0/shiroikuma-ongakuots` + `-core`)

Điểm mạnh: **Đồng bộ 0 commit behind upstream (`98e410ac` / `f818736`)**, tách bạch cực kỳ sạch phần riêng của fork.

### 3.1. `ShiroiKuma0/shiroikuma-ongakuots-core` (chỉ đúng 4 commit riêng!)

| Mã commit | Ngày | Chức năng của commit | Lý do cần tích hợp | Trạng thái AG Player |
| --- | --- | --- | --- | --- |
| `f1bd799` | 2026-08-16 | `SkCarColors.kt` (+79), `CarUiExt.kt` (+12), `shiroikuma_car.xml` (+28): **tách riêng bảng màu cho Android Auto** | Học kiến trúc token màu riêng (`AgCarColors.kt`) để màn hình **Xforce** có tương phản cao ban ngày/ban đêm | **NÊN TÍCH HỢP Ý TƯỞNG (P2)** — chưa có (không lấy màu vàng-đen của ShiroiKuma) |
| `06ffd6d` | 2026-12-23 | **Chuyển các chuỗi tiếng Anh cứng còn sót trên màn hình xe sang string resource** (`LibraryTabCarScreen`, `MediaListCarScreen`, `NowPlayingCarScreen`, `QueueCarScreen`, `SearchCarScreen`: *Queue, Queue is empty, Search songs, No results, Nothing to show*) | Đảm bảo **100% tiếng Việt trên Android Auto** (kiểm tra thêm `addItem`/`setText`, không chỉ `setTitle`) | **NÊN RÀ & PORT (P1)** — `setTitle("...")` không có, nhưng nên quét lại toàn bộ literal trên 5 file này |
| `eb95ec9` | 2026-12-20 | Tiếng Nhật cho Android Auto + gợi ý Quick-add | Dành cho bản tiếng Nhật | **KHÔNG NÊN LẤY** (AG Player dùng VI/EN) |
| `0cca61d` | 2026-12-23 | Thêm `shiroikuma.kuruma` vào danh sách car host được phép | Chỉ dùng cho app xe riêng của tác giả | **KHÔNG NÊN LẤY** (AG Player giữ Android Auto + sample host chuẩn) |

### 3.2. `ShiroiKuma0/shiroikuma-ongakuots` (App)

| Mã commit | Ngày | Chức năng của commit | Lý do cần tích hợp | Trạng thái AG Player |
| --- | --- | --- | --- | --- |
| `1cefa34` + `af2f5a1` + `77d946c` | 2026-08/09 | Trang cấu hình UI tập trung (font, màu, kích thước, bo góc) + **lưu/khôi phục từng nhóm thiết lập** + **công tắc về giao diện gốc** | Cho phép tinh chỉnh giao diện xe/điện thoại mà vẫn quay về gốc an toàn | **CÂN NHẮC (P3)** — lớn, không nên merge toàn bộ |
| `33b4202` | 2026-12-08 | **Tự reload Home sau lần tải lỗi** + nhãn nút Retry | Hết màn hình trắng khi mở app lúc mạng chưa kịp lên | **NÊN TÍCH HỢP (P2)** — chưa kiểm có sẵn chưa |
| `b5c12ed` + `0693999` + `75d836d` | 2026-12-08/14 | **Quản lý versionCode theo số tracked rõ ràng + changelog riêng của fork + tách `.claude/CLAUDE.md`** | Quy trình duy trì fork siêu sạch, tránh ghi đè build cũ | **NÊN HỌC QUY TRÌNH (P2)** |
| `c2191db` / `fd4a005` / `1b86adc` | 2026-11/12 | Áp dụng theme đen-vàng & tiếng Nhật toàn app | Sở thích cá nhân tác giả | **KHÔNG NÊN LẤY** |

---

## 4. Joseo (`SrCapuchino/joseo`, `main` + branch ẩn **`core`**)

> **Phát hiện quan trọng:** `.gitmodules` của Joseo trỏ về **`SrCapuchino/joseo.git` nhánh `core`** — đây mới là nơi chứa những bản vá giá trị nhất!

### 4.1. `SrCapuchino/joseo` nhánh `core`

| Mã commit | Ngày | Chức năng của commit | Lý do cần tích hợp | Trạng thái AG Player |
| --- | --- | --- | --- | --- |
| `93d0e74` | 2026-12-29 | `UpcomingSongs.kt` (+25/-4), `UpcomingSongsTest.kt` (+58), 3 platform handlers: **hàng đợi không bị cạn/kẹt bài sau vài bài** | Vá lỗi trực tiếp của hệ thống queue mới (`ccd3a55`) | **NÊN TÍCH HỢP (P1)** — `UpcomingSongs` **chưa có** |
| `b37c589` | 2026-12-29 | 3 platform handlers (+21/-4 mỗi cái): **danh sách từ Library tự nối tiếp bằng bài tương tự khi hết list** | Trải nghiệm nghe xuyên suốt trên xe mà không phải bấm chọn lại list | **NÊN TÍCH HỢP (P1)** — chưa có |
| `da379cf` | 2026-12-29 | `StandIns.kt` (+146), `StandInsTest.kt` (+115), `StreamRepositoryImpl.kt`, `MpvPlayerAdapter.kt`: **ưu tiên tuyến chạy ổn, hỏi lại link bị từ chối, tìm bản thay thế cho bài không khả dụng, tự xóa cache hỏng** | Tăng mạnh tỷ lệ phát thành công trên cả Android lẫn Desktop mpv | **NÊN TÍCH HỢP (P1)** — `StandIns` **chưa có** |
| `4dc7b25` | 2026-12-23 | `UpcomingLinks.kt` (+183), `UpcomingLinksTest.kt` (+152): **chuẩn bị sẵn stream link của các bài kế tiếp trong queue** | Chuyển bài gần như tức thì, giảm ngắt quãng trên mạng yếu | **NÊN TÍCH HỢP (P2)** — chưa có |
| `78de57f` | 2026-12-23 | `Extractor.android.kt` / `Extractor.jvm.kt` (+21/-1): **tự thử lại không đăng nhập (signed-out) khi bài bị từ chối lúc đăng nhập** | Khắc phục lỗi 403 / `LOGIN_REQUIRED` cá biệt cho 1 số bài | **NÊN TÍCH HỢP (P1)** — rất gọn, rủi ro thấp! |
| `87e1dcb` | 2026-12-23 | `Extractor.android.kt` / `Extractor.jvm.kt` (+11/-3): **lần retry của bài này không làm đổi client của bài khác** | Chống race-condition ngẫu nhiên khi tải song song | **NÊN TÍCH HỢP (P1)** — cực gọn! |
| `b3f1ee3` | 2026-12-23 | `EvenVolume.kt` (+96), `EvenVolumeTest.kt` (+43): **chuẩn hóa âm lượng trên Desktop bằng mpv gain** | Cân bằng âm lượng giữa các bài trên Windows AG Player | **NÊN TÍCH HỢP (P2)** — chưa có |
| `3b2f163` | 2026-12-23 | `OwnVolume.kt` (+90), `PlayerVolume.kt` (+43): **âm lượng riêng trên Windows không đụng Volume Mixer hệ thống** | Hữu ích trên Windows Desktop | **CÂN NHẮC (P2)** — kiểm tra tương thích Rust/mpv |
| `6110fa1` + `05ce8ca` + `cb4ef95` | 2026-12-23 | Import playlist từ tốn (không bị rate-limit), báo rõ bài không tìm thấy, cho phép import vào Favorites | Bổ trợ hoàn hảo cho `baotrq/core 9854388` | **NÊN TÍCH HỢP (P2)** |
| `dbbed27` -> `5ed0673` | 2026-12-23 | Tìm link song song -> **đã bị revert** | Gây lỗi tải stream | **KHÔNG NÊN LẤY** |
| `8de6af2` / `172d641` / `620ec23` | 2026-12-23/27 | Đồng bộ thư viện ngoài mạng qua Firebase ("sealed mailbox") + phòng nghe chung | Phụ thuộc dịch vụ cloud bên thứ 3 | **KHÔNG NÊN LẤY** (AG Player giữ private/local) |

### 4.2. `SrCapuchino/joseo` nhánh `main` (App)

| Mã commit | Ngày | Chức năng của commit | Lý do cần tích hợp | Trạng thái AG Player |
| --- | --- | --- | --- | --- |
| `ff32be9` | 2026-12-29 | `ScreenClock.kt` (+46), `PlaybackIndicators.kt`, `MiniPlayer.kt`, `NowPlayingScreen.kt`, `UIExt.kt`: **gom nhịp clock để giảm số lần redraw UI player (~20 -> ~4 fps theo báo cáo tác giả)** | Giảm nóng máy & tiết kiệm pin rõ rệt trên Android | **NÊN TÍCH HỢP (P1)** — `ScreenClock` **chưa có** |
| `c6addda` | 2026-12-29 | Con trỏ submodule tới `core 93d0e74` (nút Next không bị hết bài) | Khắc phục kẹt nút Next | **NÊN TÍCH HỢP (P1)** |
| `f69b937` | 2026-12-29 | Con trỏ submodule tới `core b37c589` (Library list tự nối tiếp) | Phát nhạc liền mạch trên xe | **NÊN TÍCH HỢP (P1)** |
| `29a4b55` | 2026-12-27 | Trang chủ Flow mới với moods & mixes | Ý tưởng UX hay, nhưng thay đổi giao diện Home lớn | **CÂN NHẮC (P3)** |
| `4f83d5f` / `01f2af5` | 2026-12-23 | Cập nhật Windows kể cả khi app đang mở | Đã có tương đương (`-DeferRegistrationWhenPackagesAreInUse`) | **ĐÃ CÓ** |
| `60193d4` / `ac4a6bd` / `0993d17` | 2026-12-22/27 | Firebase sync ngoài mạng, đổi brand Joseo/Musiquita | Không phù hợp định hướng AG Player | **KHÔNG NÊN LẤY** |

---

## 5. Musikku (`cuong-tran/Musikku` + **`cuong-tran/simpmusic_core`**)

### 5.1. `cuong-tran/Musikku` (App)

| Mã commit | Ngày | Chức năng của commit | Lý do cần tích hợp | Trạng thái AG Player |
| --- | --- | --- | --- | --- |
| `a920bff` | 2026-12-20 | `.claude/skills/musikku-upstream-sync/SKILL.md` (+50/-8): **bắt buộc build + test Android emulator trước mỗi lần push sync** | Ngăn lỗi compile/crash lọt lên `personal/release-candidate` | **NÊN HỌC QUY TRÌNH (P1)** |
| `b3b63da` | 2026-11-19 | **Tag version trước khi rebase/sync trên đúng nhánh fork** | Rollback tức thì nếu upstream sync gây lỗi | **NÊN HỌC QUY TRÌNH (P2)** |
| `21f2b69` | 2026-12-20 | `UpdateInstaller.jvm.kt` (+8/-2): fix `ProcessBuilder.Redirect.DISCARD` (output-only) ném lỗi khi dùng cho `redirectInput` | Ghi nhớ nếu sau này thêm Mac/Linux self-update | **CÂN NHẮC (P3)** (Windows AG Player dùng MSIX) |
| `ffb5f37` | 2026-11-22 | Auto-update từ GitHub Releases của fork | Updater tham khảo | **ĐÃ VƯỢT** (AG Player có RSA/SHA-256 + mDNS Wi-Fi relay + Range resume) |
| `a289c76` + `74e691c` + `c46199b` | 2026-10-19 | Swipe xóa file đã tải trong Downloaded + spring back khi hủy vuốt + xóa off-main-thread | Tối ưu quản lý tải xuống | **ĐÃ CÓ** (đã merge upstream `PR #2709`) |
| `db0f292` + `78192b9` | 2026-12-02 | Hiện trạng thái đang xử lý khi bấm thích YouTube Liked | UX nút Like | **ĐÃ CÓ** (đã merge upstream `PR #3006`) |
| `a2ad2aa` / `9749320` / `dc264ed` | 2026-10/11 | Bỏ popup promo, màu đỏ lá phong, Windows installer riêng | Branding Musikku | **KHÔNG NÊN LẤY** |

### 5.2. `cuong-tran/simpmusic_core`

| Mã commit | Ngày | Chức năng của commit | Lý do cần tích hợp | Trạng thái AG Player |
| --- | --- | --- | --- | --- |
| `9152ec6` | 2026-11-04 | Reset `lastException = null` trong `singleThreadedDownload` khi retry | Tránh báo lỗi giả khi tải lại thành công | **ĐÃ PORT** (`core #53` tại `Ytmusic.kt:1525`) |
| `5207bdc` | 2026-11-04 | **Xóa file cũ trước mỗi lần tải (kể cả lần thử đầu tiên)** trong `singleThreadedDownload` | Tránh ghi đè xuyên qua file cũ / hard-link hỏng | **NÊN TÍCH HỢP (P2)** — diff 17 dòng siêu gọn! |
| `8a340c2` / `60fbe29` | 2026-10/11 | Đổi tên notification channel & Linux MPRIS entry theo Musikku | Đã có `notification_channel_name` bản địa hóa (`core #87`) | **ĐÃ CÓ** |
| `c50e8f8` | 2026-10-16 | Không hiển thị launch banner từ upstream SimpMusic | Sạch trải nghiệm cá nhân | **CÂN NHẮC (P2)** — kiểm tra AG Player còn hiện remote banner không |

---

## 6. SimpMusic Tasker (`david007co/SimpMusic`, `feature/tasker-playlist-intent`)

Nguồn đã đọc đầy đủ: `FORK.md` (`6,252 bytes`) + 18 commit riêng trên branch `feature/tasker-playlist-intent`.

| Mã commit | Ngày | Chức năng của commit | Lý do cần tích hợp | Trạng thái AG Player |
| --- | --- | --- | --- | --- |
| `c990950` + `7f85890` | 2026-10-05 | **Android Intent mở & tự phát playlist *Mix for you* theo tên** (`io.github.*.action.OPEN_PLAYLIST`, extras `playlist_name` + `request_id` chống lặp, opt-in consent, giữ nguyên nhạc nếu lookup lỗi/hủy) | Kết hợp **Tasker / MacroDroid / Samsung Modes & Routines**: *"khi Bluetooth kết nối Mitsubishi Xforce -> tự phát playlist 'My Supermix'"* (không cần đợi Gemini!) | **NÊN TÍCH HỢP (P2)** — chưa có (`OPEN_PLAYLIST` không tồn tại). *Đề xuất mở rộng thêm cho cả **local playlist** theo tên!* |
| `b08ad80` + `fbc0dec` + `70a7651` | 2026-10-05..12 | Watcher phát hiện release upstream + integration PR có pinned checks + CI kiểm thử trước phát hành | Chuẩn hóa quy trình giữ fork đồng bộ an toàn | **NÊN HỌC QUY TRÌNH (P2)** |
| `96e1a24` / `a2925fb` | 2026-12-20 | Đồng bộ SimpMusic `v2.9.0` + Android SDK `37.2` trong CI | AG Player đã ở `2.9.0` mới hơn (`98e410ac`+) | **ĐÃ CÓ** |

---

## 7. Đề xuất Lộ Trình Tích Hợp Thực Tế (Nhỏ, Sạch, Dễ Test)

### Đợt **`qa-74`** (P1 — Giai đoạn 1: Sửa lỗi thật, độ ổn định cao, ích lợi ngay cho Xforce & hằng ngày)
0. **Fix triệt để lỗi Mix trên Android (`ClientRequestException: POST 401 Unauthorized`):**
   - Triệu chứng thực tế: bấm vào tab **Mix** trên Android báo lỗi `ClientRequestException` **`POST 401`**.
   - Phạm vi cần sửa & kiểm chứng (sau phần parser `core #63` đã port ở `de2918f`):
     - Kiểm tra `Ytmusic.ytClient()` (`setLogin = true`): header `Authorization` (`SAPISIDHASH` / `SAPISID1PHASH` / `SAPISID3PHASH`), `X-Goog-Authuser`, `X-Goog-Pageid`, `x-origin`, đồng bộ `cookie` / `cookieMap` và **session race** khi màn hình Mix gọi `getMixedForYou()` trước khi cookie/account kịp nạp (kết hợp tách `YouTubeSession` từ `baotrq/core 929d42a`).
     - Rà trường hợp cookie YouTube hết hạn / brand account trả `401`: map sang lỗi rõ nghĩa tiếng Việt trong `LibraryViewModel.getYouTubeMixedForYou()` / `MixForYouScreen.kt` (hướng dẫn đăng nhập lại, kèm nút Thử lại) thay vì bắn raw `ClientRequestException: POST ... 401` lên toast.
     - Viết unit test bao phủ trường hợp `401` (header auth thiếu/sai/session chưa nạp, không làm lộ `Cookie` hay `Authorization` trong log) và kiểm chứng lại trên Android thật.
1. **Queue — khôi phục mục *"Đã phát trước đó"* (thu gọn)** trong `QueueList.kt` + `AppleMusicQueueView.kt` (đáp ứng trực tiếp yêu cầu người dùng).
2. **Queue không bao giờ cạn & tự nối tiếp:** port **`joseo:core 93d0e74`** (`UpcomingSongs` + tests) và **`joseo:core b37c589`** (library list nối tiếp).
3. **Extractor chống lỗi 403 / race:** port **`joseo:core 78de57f`** (retry signed-out khi bị từ chối) + **`joseo:core 87e1dcb`** (cô lập client khi retry).
4. **Import & Playlist bugs (Nhạc Nhẽo):** port **`baotrq/core 9854388` + `app cb48e9d`** (import signed-out trước), **`baotrq/core 91672c9`** (xóa đúng 1 bản sao trùng), **`baotrq/core 302a20b`** (shuffle toàn bộ playlist).
5. **Pin, AudioFocus & giảm nóng máy:** port **`joseo ff32be9`** (`ScreenClock` giảm redraw), **`Muzix 28e0407`** (pin/WakeLock/Wi-Fi wakeup), **`Muzix 99199f3`** (AudioFocus duck recovery cho Google Maps trên xe).
6. **Android Auto 100% tiếng Việt:** rà theo **`ShiroiKuma core 06ffd6d`** mọi literal tiếng Anh còn sót trong `media3/carapp/`.

### Đợt **`qa-75`** (P2 — Trải nghiệm mượt, Desktop, Tự động hóa xe)
1. **`joseo:core da379cf`** (`StandIns` + xóa cache hỏng) và **`4dc7b25`** (`UpcomingLinks` preload link kế tiếp).
2. **`baotrq/core f37774b`** (`MusicDatabaseMigrations` đa nền tảng + test đường migration) và **`baotrq/core b38a14b`** (chọn YouTube transcript theo ngôn ngữ hát).
3. **`baotrq/project-2b db61378`** (tìm kiếm xuyên suốt Settings + tắt marquee).
4. **`Muzix 9d137d2`** (xóa nháy đen khi resume & trễ 1s animated artwork) + **`c7201f0`/`8364467`** (offline artwork cache-first).
5. **`joseo:core b3f1ee3`** (`EvenVolume` chuẩn hóa âm lượng Desktop mpv) + **`cuong-tran/simpmusic_core 5207bdc`** (xóa file cũ trước mỗi lần tải).
6. **`ShiroiKuma core f1bd799`** (tách token `AgCarColors.kt` tương phản cao cho màn hình Xforce).
7. **`SimpMusic Tasker c990950`** (Intent mở & phát playlist theo tên, mở rộng hỗ trợ cả local playlist).

### Đợt **`qa-76`** (P3 — Chỉ làm khi thực sự cần)
- `Muzix 2d27afd`/`2003aa5` (Float32 Vicanek EQ / ReplayGain / BS2B crossfeed)
- `Muzix 24c4247`/`ca9e337` (tab phát file âm thanh trên thiết bị)
- `baotrq/core ba10255` (dynamic proxy selector)
- `baotrq/core 53ad6d7` / `b8c9cda` (matched music videos)
- `ShiroiKuma 1cefa34` (tùy biến sâu font/màu/bo góc + export/import từng nhóm)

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
- **`joseo:core 3b2f163` (`OwnVolume`):** `MpvPlayer.kt` chủ ý dùng `ao-volume` để phản hồi trượt âm lượng tức thì không trễ buffer 1–2s (có fallback software volume khi thiết bị không lộ mixer); không đổi mặc định khi chưa có yêu cầu cụ thể về Volume Mixer Windows.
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

### Mục lớn còn thật sự chưa có (ứng viên cho `qa-78`+)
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





