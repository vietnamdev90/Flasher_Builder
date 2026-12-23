# Flasher & OTA (Unified Android App)

Ứng dụng Android hợp nhất hai công cụ **Flasher Builder** (`vietnamdev90/Flasher_Builder`) và **OTA Slot** (`vietnamdev90/OTA`) vào một APK duy nhất (`arm64-v8a`), hỗ trợ song ngữ **Tiếng Việt / English**.

## Tính năng chính / Key Features

- **Màn hình chính (Main Home Screen):** Hai lựa chọn trực quan:
  1. **Flash Builder** — Đóng gói Flasher / super package từ Full OTA ZIP hoặc URL (Chaquopy Python 3.11 + `otaripper`, `aria2c`, `lpmake`, `fastzip`).
  2. **OTA** — Tách `payload.bin`, gỡ/thêm APK hệ thống, chỉnh sửa XML (`etc/config`, `etc/extension`), đóng gói EXT4 và flash vào slot A/B không hoạt động (Root + `libotaworker.so`, `mke2fs`, `e2fsck`, `selinuxlabel`).
- **Đa ngôn ngữ Việt / Anh (VI / EN):**
  - Tự động theo ngôn ngữ hệ thống (`values/strings.xml` tiếng Anh, `values-vi/strings.xml` tiếng Việt).
  - Nút chuyển nhanh **VI / EN** ngay trên thanh tiêu đề của Màn hình chính, Flash Builder và OTA Slot.

## Build qua GitHub Actions

1. Giải nén và push toàn bộ mã nguồn lên repository GitHub (nhánh `main`).
2. Vào tab **Actions** → chạy workflow **Build Flasher & OTA Unified APK (arm64-v8a)**.
3. Tải file APK hợp nhất tại mục **Artifacts** (`FlasherOTA-arm64-v8a-debug`).
