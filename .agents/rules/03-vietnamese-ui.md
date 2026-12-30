---
trigger: model_decision
description: Mandatory 100% Vietnamese UI copy quality rules, STE-lite microcopy guidelines, canonical UI glossary, and STE-lite docs writing standards for strings.xml, Compose UI text, and docs/**.
---

# 03 — Vietnamese UI Copy Quality & STE-Lite Standards

Applies to `app/src/main/res/values/strings.xml`, user-facing Compose UI text, and `docs/**`.

## 1. STE-Lite Microcopy Guidelines (100% Vietnamese UI)

- **Buttons & CTAs**: Start with one direct imperative verb, 1–3 words (`Lưu`, `Xóa`, `Tải xuống`, `Thử lại`, `Nghe tiếp`). Ban vague `OK`.
- **Empty States**: State 1 concrete fact (what is empty) + 1 clear next action.
- **Snackbar & Error Messages**: Follow `[What failed] + [Next step]` in active voice without empty apologies or raw English exceptions/internal jargon.
- **Natural Phrasing**: Keep product/source names (`AppTruyen`, `SsTruyện`, `Wikidich`, `VieNeu`) and format args (`%1$s`, `%d`) verbatim. Apply to new and edited strings.

## 2. Vietnamese Copy Quality Rules (BẮT BUỘC)

1. **Rõ nghĩa và đầy đủ thay vì rút gọn mơ hồ**: Viết đầy đủ ngữ nghĩa để người dùng hiểu ngay không cần đoán (`"Xóa truyện"`, `"Tải chương"`, `"Bộ lọc nguồn"`).
2. **Tiêu chuẩn văn viết tiếng Việt chuyên nghiệp**: Không dùng văn nói, khẩu ngữ hay từ lóng. Nhất quán `"Hãy..."` cho hướng dẫn và khôi phục lỗi (tránh `"Vui lòng..."`); tránh viết tắt kiểu `"30p"`, `"vd:"`, `"Đã chép"`.
3. **Giữ nguyên thuật ngữ chuyên ngành khi dịch gây hiểu sai**: Giữ nguyên `TTS`, `ONNX`, `DoH`, `Cookie`, `Cloudflare`, `ZIP`, `EPUB`, `DNS` thay vì dịch máy gượng.
4. **Đúng ngữ pháp tiếng Việt tự nhiên**: Tránh đảo ngữ ngược, thiếu từ nối/chỉ định, bị động dịch máy (`"đã được..."`), và lặp từ thừa sau `"Đã ..."` (`xong`, `thành công`, `hoàn tất`).

## 3. Fixed Canonical Vietnamese UI Glossary (AppTruyen)

| EN | Canonical VI | Usage |
| :--- | :--- | :--- |
| `Story` | `Truyện` | App-wide standard |
| `Chapter` | `Chương` | Reader, downloader, and progress views |
| `Library` / `Bookshelf` | `Thư viện` / `Tủ truyện` | Match navigation destination naming |
| `Source` | `Nguồn truyện` | Discovery, filter, and scraper labels |
| `Dictionary` / `Text Replacement` | `Từ điển thay thế` | Text replacement UI and dialogs |
| `Audio` / `Read aloud` | `Nghe truyện` / `TTS` | Keep `TTS` for engine/technical settings |
| `Backup` / `Restore` | `Sao lưu` / `Khôi phục` | Data backup flows |
| `Download` / `Cache` | `Tải xuống` / `Bộ nhớ đệm` | Offline chapter storage |
| `Settings` / `Theme` | `Cài đặt` / `Giao diện` | Preferences screens |
| `Delete` vs `Remove` | `Xóa` vs `Gỡ` | `Xóa` = permanent delete; `Gỡ` = detach/unlink |
| `Cancel` | `Hủy` | Standard tone mark `Hủy` (avoid `Huỷ`) |
| `Retry` / `Copy` | `Thử lại` / `Sao chép` | Recovery and clipboard actions |
| `Sign in` / `Sign out` | `Đăng nhập` / `Đăng xuất` | Source authentication |
| `File` | `Tệp` | Avoid raw `file` in new Vietnamese copy |

## 4. STE-Lite Technical Writing (`docs/**`)

- **Procedural vs. Descriptive**: Procedural steps start with 1 imperative verb (`Create`/`Tạo`, `Run`/`Chạy`), 1 action per step, conditions before actions. Descriptive prose uses 1 main idea per sentence in active voice naming the concrete actor.
- **Consistency & Zero Fluff**: Reuse 1 canonical term per concept. Ban `"mượt mà"`, `"mạnh mẽ"`, `"toàn diện"`, `"tối ưu hóa tối đa"`, `"seamlessly"`, `"robust"`, `"comprehensive"`, `"leverage"`, `"delve"`.
- **Untouchables**: Preserve code blocks, file paths, symbols, CLI commands, regexes, schemas, exact errors, and verdict tokens (`[PLAN_APPROVED]`, `[CHANGES_REQUESTED]`, `[AWAITING_CRITIC]`, `[BLOCKER]`, `[MAJOR]`, `[MINOR]`).
- Advisory only — never a `[BLOCKER]` unless wording creates concrete technical risk.
