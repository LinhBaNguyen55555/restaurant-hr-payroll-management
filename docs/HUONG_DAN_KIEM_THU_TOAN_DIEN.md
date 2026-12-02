# HƯỚNG DẪN & KỊCH BẢN KIỂM THỬ TOÀN DIỆN HỆ THỐNG (F00 → F08 & EMPLOYEE PWA)

**Hệ thống:** Quản trị Nhân sự, Xếp ca, Chấm công Sinh trắc PWA, Giám sát Tuân thủ & Phụ cấp Nhà hàng — **Atelier Gastronomie (DT06)**  
**Kiến trúc công nghệ:** Backend Spring Boot 4.1.2 (Java 27 · Hibernate 7.4) · Frontend React 19 + TypeScript + Vite 8 + VitePWA · CSDL **MySQL 8 (`restaurant_hr_payroll_management`)**  
**Phiên bản xuất bản:** Markdown (`HUONG_DAN_KIEM_THU_TOAN_DIEN.md`) · Word (`HUONG_DAN_KIEM_THU_TOAN_DIEN.docx`) · Bản in PDF A4 (`HUONG_DAN_KIEM_THU_TOAN_DIEN.pdf`)  
**Tài liệu liên quan:** [README.md](../README.md) · [HUONG_DAN_KIEM_THU_CHI_TIET.md](HUONG_DAN_KIEM_THU_CHI_TIET.md) · [KICH_BAN_KIEM_THU_TOAN_BO_HE_THONG.md](KICH_BAN_KIEM_THU_TOAN_BO_HE_THONG.md)

---

## MỤC LỤC

1. [Tổng quan Kết quả Kiểm thử Hệ thống & Môi trường](#1-tổng-quan-kết-quả-kiểm-thử-hệ-thống--môi-trường)
2. [Hướng dẫn Khởi chạy & Chạy Bộ Kiểm thử Tự động](#2-hướng-dẫn-khởi-chạy--chạy-bộ-kiểm-thử-tự-động)
3. [Bản đồ Cơ sở dữ liệu & Tài khoản Thực tế trong Live MySQL](#3-bản-đồ-cơ-sở-dữ-liệu--tài-khoản-thực-tế-trong-live-mysql)
4. [Ma trận Phân quyền 8 Vai trò RBAC & Nguyên tắc Phân tách Nhiệm vụ (SoD)](#4-ma-trận-phân-quyền-8-vai-trò-rbac--nguyên-tắc-phân-tách-nhiệm-vụ-sod)
5. [Kịch bản Kiểm thử Chi tiết Toàn hệ thống (F00 → F08 & PWA)](#5-kịch-bản-kiểm-thử-chi-tiết-toàn-hệ-thống-f00--f08--pwa)
   - [F00 · Xác thực, MFA TOTP, Brute-force, Phiên & Kiểm toán](#f00--xác-thực-mfa-totp-brute-force-phiên--kiểm-toán)
   - [F01 · Pháp nhân, Chi nhánh, Địa điểm GPS Geofence & Điều chuyển](#f01--pháp-nhân-chi-nhánh-địa-điểm-gps-geofence--điều-chuyển)
   - [F02 · Hồ sơ Nhân sự, Hợp đồng, MiLoG 2026, Minijob, Hạn chế & CSV Import](#f02--hồ-sơ-nhân-sự-hợp-đồng-milog-2026-minijob-hạn-chế--csv-import)
   - [F03 · Mẫu ca, Xếp lịch tuần, Ca mở (Open Shifts), Luật Đức & Đổi ca](#f03--mẫu-ca-xếp-lịch-tuần-ca-mở-open-shifts-luật-đức--đổi-ca)
   - [F04 · Chấm công Live Berlin, Nghỉ giải lao, Quét quên Check-out & Bổ sung thủ công](#f04--chấm-công-live-berlin-nghỉ-giải-lao-quét-quên-check-out--bổ-sung-thủ-công)
   - [PWA · Employee PWA: Khuôn mặt 128D, Liveness, GPS Geofencing, DSGVO Art. 9 & Offline Sync](#pwa--employee-pwa-khuôn-mặt-128d-liveness-gps-geofencing-dsgvo-art-9--offline-sync)
   - [F05 · Đối soát giờ công, Đơn điều chỉnh leo thang HR & Khóa kỳ](#f05--đối-soát-giờ-công-đơn-điều-chỉnh-leo-thang-hr--khóa-kỳ)
   - [F06 · Nghỉ phép năm (nửa ngày, hoàn phép 2 bước), Nghỉ ốm eAU & Nghỉ bù ArbZG §11](#f06--nghỉ-phép-năm-nửa-ngày-hoàn-phép-2-bước-nghỉ-ốm-eau--nghỉ-bù-arbzg-11)
   - [F07 · Ngày lễ 16 Bang, Phiên bản Chính sách & Phụ cấp SFN (§3b EStG / §1 SvEV)](#f07--ngày-lễ-16-bang-phiên-bản-chính-sách--phụ-cấp-sfn-3b-estg--1-svev)
   - [F08 · Giám sát Tuân thủ Thời giờ Làm việc, Nhóm bảo vệ & Sign-off không xóa lịch sử](#f08--giám-sát-tuân-thủ-thời-giờ-làm-việc-nhóm-bảo-vệ--sign-off-không-xóa-lịch-sử)
6. [Bộ Truy vấn Đối soát Trực tiếp trong MySQL Workbench](#6-bộ-truy-vấn-đối-soát-trực-tiếp-trong-mysql-workbench)
7. [Kiểm thử Thực tế trên Thiết bị Di động & Điều kiện HTTPS/PWA](#7-kiểm-thử-thực-tế-trên-thiết-bị-di-động--điều-kiện-httpspwa)
8. [Bảng Checklist Nghiệm thu Tổng thể (Sign-off)](#8-bảng-checklist-nghiệm-thu-tổng-thể-sign-off)

---

## 1. TỔNG QUAN KẾT QUẢ KIỂM THỬ HỆ THỐNG & MÔI TRƯỜNG

Toàn bộ dự án đã được kiểm chứng đồng thời trên 4 tầng: **(1) Backend Spring Boot Integration Tests (H2)**, **(2) Frontend Lint + Vitest + TypeScript/PWA Build**, **(3) Live MySQL 8 (`ddl-auto=validate`)**, và **(4) Kiểm thử E2E trên Trình duyệt thực tế** (Desktop `1440×900` & Mobile PWA `390×844`).

| Hạng mục kiểm chứng | Công cụ / Lệnh | Kết quả chuẩn đã xác minh | Ghi chú phạm vi |
| :--- | :--- | :--- | :--- |
| **Backend Integration Suite** | `.\mvnw.cmd clean test` | **52 / 52 passed**, 0 failures, 0 errors, 0 skipped | Bao phủ F00 → F08 + Employee PWA Face & GPS (`PlatformIntegrationTests`: 51, `BackendApplicationTests`: 1) |
| **Live MySQL Schema Validation** | `java -jar target\backend-0.0.1-SNAPSHOT.jar` (`ddl-auto=validate`) | **Khởi động thành công**, khớp 100% ánh xạ JPA ↔ MySQL 8 | Kết nối `jdbc:mysql://localhost:3306/restaurant_hr_payroll_management` (bao gồm `V5` & `V6`) |
| **Frontend Static Lint** | `npm.cmd run lint` (`oxlint`) | **0 warnings, 0 errors** (43 files) | Kiểm tra toàn bộ React 19 hooks, TypeScript & VitePWA |
| **Frontend Vitest Suite** | `npm.cmd test -- --run` | **8 test files / 30 tests passed** | Bao gồm `pwa-face-gps.test.tsx` (4 test: Face+GPS check-in, DSGVO Art. 9 enroll, Biometric Review SoD, Offline Queue Replay). Camera/GPS mock trong jsdom |
| **Frontend Build & PWA SW** | `npm.cmd run build` (`tsc -b && vite build`) | Thành công; **`PWA v2.0.0 generateSW`** (`28 entries`, `9129.52 KiB`) | Đóng gói `manifest.webmanifest`, `sw.js` và 6 tệp weights `@vladmandic/face-api` trong `/models/` (lớn nhất `6.44 MB`) |
| **Live MySQL API E2E** | Kịch bản HTTP thật qua TOTP + CSRF + MySQL (`8080`) | **15 / 15 passed** | Xác minh `MfaGate` TOTP & anti-replay, F01 `STU-01` coords (`48.7784, 9.18`), F02 CSV Dry-Run (`5` lỗi), F06/F07 (`BE=10`, `BW=12`), F08 Export CSV, RBAC `403`, và luồng PWA Face `128D` + GPS `IN_RANGE` (`13.3m`) + `WARN_ONLY` + DSGVO Art. 17 xóa vector trong MySQL thật |
| **Browser E2E & Alignment (Live MySQL)** | Chromium `1440×900`, `768×900` & `390×844` tại `http://127.0.0.1:5173` | **Đạt toàn bộ**: `0` console error, `0` lỗi 5xx, `0` lỗi 404 asset | Kiểm tra đủ Employee, Manager & HR (qua TOTP MFA): Avatar `#people` / `#branches` `xDiff = 0px`, `#scheduling` 1 hàng (`yDiff = 0px`), `#leave` cụm nút `76px`, modal footer `yDiff = 0px`, Tablet `768×900` thu gọn drawer, `KpiStrip` F08 5 cột, `#activity` Việt hóa 100%, Mobile `390×844` `overflow-x = 0`. *(Lưu ý: Nút chọn nhanh email MySQL trên Login chỉ hiển thị ở `npm run dev`)* |

---

## 2. HƯỚNG DẪN KHỞI CHẠY & CHẠY BỘ KIỂM THỬ TỰ ĐỘNG

### 2.1. Điều kiện tiên quyết
1. **MySQL Server 8.0** (`MySQL80`) đang chạy tại cổng `3306`, có schema **`restaurant_hr_payroll_management`**.
   - Schema mới tạo từ đầu: chạy [`baseline.sql`](../backend/src/main/resources/db/mysql/baseline.sql).
   - Schema đang có dữ liệu cũ cần nâng cấp F08 và PWA Face/GPS: chạy [`V5__f08_and_gaps.sql`](../backend/src/main/resources/db/mysql/V5__f08_and_gaps.sql) rồi [`V6__employee_pwa_face_gps.sql`](../backend/src/main/resources/db/mysql/V6__employee_pwa_face_gps.sql).
2. Tệp cấu hình `backend/.env` đã điền đúng `DB_URL`, `DB_USER`, `DB_PASSWORD`, `MFA_ENCRYPTION_KEY`, `APP_BASE_URL`.
3. Đã cài **JDK 27** (`JAVA_HOME`) và **Node.js 22+ / npm**.

### 2.2. Khởi chạy hệ thống kết nối MySQL thật
- **Cách 1 (Chế độ Development đầy đủ HMR — hiển thị nút chọn nhanh tài khoản MySQL trên form Login):**
  ```powershell
  .\Start-Atelier.ps1
  ```
  *(Hoặc mở 2 terminal: `backend` chạy `.\mvnw.cmd spring-boot:run`, `frontend` chạy `npm.cmd run dev` — truy cập `http://127.0.0.1:5173`).*
- **Cách 2 (Chế độ Production PWA Preview — kích hoạt đầy đủ Service Worker `sw.js`, Precache Offline Models & `manifest.webmanifest`):**
  ```powershell
  # Terminal 1: Backend JAR kết nối MySQL
  cd backend
  .\mvnw.cmd -q -DskipTests package
  java -jar target\backend-0.0.1-SNAPSHOT.jar --server.port=8080

  # Terminal 2: Frontend PWA Preview (proxy /api -> 127.0.0.1:8080)
  cd frontend
  npm.cmd run build
  npm.cmd run preview -- --host 127.0.0.1 --port 5173
  ```
- Kiểm tra health backend:
  ```powershell
  Invoke-RestMethod http://127.0.0.1:8080/api/v1/health
  # Mong đợi: status = "UP", application = "Restaurant HR & Payroll Management System"
  ```

### 2.3. Chạy toàn bộ bộ kiểm thử tự động (Regression)
*(Trên Windows PowerShell luôn dùng `npm.cmd` để tránh lỗi ExecutionPolicy của `npm.ps1`)*:

```powershell
# 1. Backend Spring Boot + H2 (52 test cases toàn hệ thống)
cd backend
.\mvnw.cmd clean test

# 2. Frontend Oxlint + Vitest (8 files / 30 tests) + TypeScript & VitePWA Build
cd ..\frontend
npm.cmd run lint
npm.cmd test -- --run
npm.cmd run build
```

---

## 3. BẢN ĐỒ CƠ SỞ DỮ LIỆU & TÀI KHOẢN THỰC TẾ TRONG LIVE MYSQL

### 3.1. Danh sách Tài khoản Thực tế trong bảng `user_accounts`

> ⚠️ **Lưu ý quan trọng khi kiểm thử với Live MySQL:**
> - **Tài khoản `@atelier.local`** (`demo-admin`, `demo-hr`, `demo-mgr`, `demo-emp`) dùng mật khẩu demo **`Atelier!2026Demo`**.
> - **Tài khoản `@restaurant.example`** dùng mật khẩu được thiết lập khi seed DB thật; nếu cần đặt lại trong môi trường test, đăng nhập tài khoản quản trị vào **Tài khoản & Phân quyền (`#access`)** → bấm tạo liên kết đặt lại mật khẩu 1 lần (`POST /api/v1/iam/users/{id}/reset-link`).
> - Khi test **quyền hạn chế của một vai trò đơn lẻ** (ví dụ `RESTAURANT_MANAGER` không được xem lương F02 hay ký duyệt Blocker F08), hãy dùng đúng tài khoản chỉ mang 1 vai trò (`tobias.hoffmann@restaurant.example`, `manager@atelier.local`, `anna.mueller@restaurant.example`, `employee@atelier.local`, hoặc tạo user test riêng).

| ID User | Email đăng nhập | Tên hiển thị | Vai trò (`roles`) | Pháp nhân (`legal_entity_ids`) | Chi nhánh (`branch_ids`) | Hồ sơ NV liên kết | MFA (`mfa_enabled`) |
| :---: | :--- | :--- | :--- | :---: | :--- | :---: | :---: |
| `admin` | `admin@restaurant.example` | Administrator | `SYSTEM_ADMIN`, `HR_OFFICER`, `RESTAURANT_MANAGER`, `PAYROLL_OFFICER` | `1, 2` | `1, 2, 3, 4, 5` | *(Không có)* | `1` (Bật) |
| `1` | `lukas.schneider@restaurant.example` | Lukas Schneider | `SYSTEM_ADMIN`, `HR_OFFICER`, `RESTAURANT_MANAGER` | `1` (`DEMO-BW`) | `1` (`STU-01`) | `#1` (`E-0001`) | `1` (Bật) |
| `10` | `daniel.krueger@restaurant.example` | Daniel Krüger | `HR_OFFICER`, `PAYROLL_OFFICER` | `2` (`DEMO-NORTH`) | `4` (`BER-01`) | `#10` (`E-0010`) | `0` (Cần thiết lập MFA lần đầu) |
| `5` | `tobias.hoffmann@restaurant.example` | Tobias Hoffmann | **`RESTAURANT_MANAGER`** *(thuần)* | `1` | `2` (`KAR-01`) | `#5` (`E-0005`) | `0` |
| `7` | `katharina.wagner@restaurant.example` | Katharina Wagner | **`RESTAURANT_MANAGER`** *(thuần)* | `1` | `3` (`FRE-01`) | `#7` (`E-0007`) | `0` |
| `9` | `jonas.richter@restaurant.example` | Jonas Richter | **`RESTAURANT_MANAGER`** *(thuần)* | `2` | `5` (`MUC-01`) | `#9` (`E-0009`) | `0` |
| `2` | `anna.mueller@restaurant.example` | Anna Müller | **`EMPLOYEE`** *(thuần)* | `1` | `1` (`STU-01`) | `#2` (`E-0002`) | `0` |
| `3` | `markus.weber@restaurant.example` | Markus Weber | **`EMPLOYEE`** *(thuần)* | `1` | `1` (`STU-01`) | `#3` (`E-0003`) | `0` |
| `4` | `sophie.fischer@restaurant.example` | Sophie Fischer | **`EMPLOYEE`** *(thuần)* | `1` | `1` (`STU-01`) | `#4` (`E-0004` · **MuSchG**) | `0` |
| `6` | `felix.bauer@restaurant.example` | Felix Bauer | **`EMPLOYEE`** *(thuần)* | `1` | `2` (`KAR-01`) | `#6` (`E-0006` · **JArbSchG**) | `0` |
| `8` | `leonie.becker@restaurant.example` | Leonie Becker | **`EMPLOYEE`** *(thuần)* | `2` | `4` (`BER-01`) | `#8` (`E-0008`) | `0` |
| `demo-admin` | `admin@atelier.local` | Alex Morgan (Admin) | `SYSTEM_ADMIN`, `HR_OFFICER`, `RESTAURANT_MANAGER` | *(trống)* | `1, 2, 3` | *(Không có)* | `1` (Bật) |
| `demo-hr` | `hr@atelier.local` | Lena Fischer (HR) | **`HR_OFFICER`** *(thuần)* | `1` | `1, 2, 3` | *(Không có)* | `0` (Cần thiết lập MFA lần đầu) |
| `demo-mgr` | `manager@atelier.local` | Jonas Weber (Manager) | **`RESTAURANT_MANAGER`** *(thuần)* | *(trống)* | `1` (`STU-01`) | *(Không có)* | `0` |
| `demo-emp` | `employee@atelier.local` | Emma Schneider (Employee) | **`EMPLOYEE`** *(thuần)* | *(trống)* | `1` (`STU-01`) | `#11` (`E-0011`) | `0` |

### 3.2. Chi nhánh, Địa điểm làm việc & Tọa độ GPS Geofence trong MySQL (`V6`)

| Branch ID | Mã (`code`) | Tên chi nhánh | Bang / Thành phố | Địa điểm (`work_locations`) | Vĩ độ (`lat`) | Kinh độ (`lng`) | Bán kính / Chế độ |
| :---: | :---: | :--- | :--- | :--- | :---: | :---: | :---: |
| `1` | `STU-01` | Demo Stuttgart Mitte | `BW` · Stuttgart | `1 · Service`, `2 · Küche` | `48.7784` | `9.1800` | `150m` · `WARN_ONLY` |
| `2` | `KAR-01` | Demo Karlsruhe City | `BW` · Karlsruhe | `3 · Service`, `4 · Küche` | `49.0094` | `8.4040` | `150m` · `WARN_ONLY` |
| `3` | `FRE-01` | Demo Freiburg Altstadt | `BW` · Freiburg im Breisgau | `5 · Service` | `47.9977` | `7.8522` | `150m` · `WARN_ONLY` |
| `4` | `BER-01` | Demo Berlin Mitte | `BE` · Berlin | `6 · Service`, `8 · Payroll` | `52.5200` | `13.4050` | `150m` · `WARN_ONLY` |
| `5` | `MUC-01` | Demo München Zentrum | `BY` · München | `7 · Management` | `48.1351` | `11.5820` | `150m` · `WARN_ONLY` |

---

## 4. MA TRẬN PHÂN QUYỀN 8 VAI TRÒ RBAC & NGUYÊN TẮC PHÂN TÁCH NHIỆM VỤ (SOD)

### 4.1. Quyền thực tế theo [`Access.java`](../backend/src/main/java/com/restaurant/hrpayroll/service/Access.java)

Quy ước: ✅ Được phép (trong phạm vi Legal Entity / Branch) · 👤 Chỉ dữ liệu của chính mình · 🔒 Xem dạng ẩn danh thông tin nhạy cảm (`F08.04`) · ❌ Bị chặn (`403 Forbidden`).

| Nhóm quyền / Nghiệp vụ | `SYSTEM_ADMIN` | `HR_OFFICER` | `RESTAURANT_MANAGER` | `EMPLOYEE` | `PAYROLL_OFFICER` | `FINANCE_APPROVER` | `AUDITOR` | `DPO` |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **Bắt buộc MFA TOTP** | **Bắt buộc** | **Bắt buộc** | Tùy chọn | Tùy chọn | **Bắt buộc** | **Bắt buộc** | **Bắt buộc** | **Bắt buộc** |
| **F00 · IAM (`iam.read`, `iam.write`)** | ✅ | ❌ | ❌ | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F00 · Nhật ký Audit (`audit.read`)** | ✅ | ✅ | ❌ | ❌ | ❌ | ❌ | ✅ | ✅ |
| **F01 · Đọc Tổ chức (`org.read`)** | ✅ | ✅ | ✅ | ❌ | ✅ | ✅ | ✅ | ✅ |
| **F01 · Tạo Pháp nhân (`POST /org/entities`)** | ✅ Duy nhất | ❌ (`403`) | ❌ | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F01 · Sửa Chi nhánh/Địa điểm & Điều chuyển (`org.write`, `assignment.write`)** | ✅ | ✅ | ❌ | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F02 · Danh sách NV cơ bản (`workforce.read`)** | ✅ | ✅ | ✅ | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F02 · Hợp đồng, Lương, Hạn chế, Import CSV (`workforce.write`)** | ❌ (`403`) | ✅ | ❌ (`403`) | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F03 · Xếp lịch, Công bố, Mở/Duyệt ca, Đổi ca (`schedule.write`)** | ✅ | ✅ | ✅ | 👤 Đổi/nhận ca của mình | ❌ | ❌ | ❌ | ❌ |
| **F04 · Chấm công, Nghỉ & Xem công cá nhân** | 👤 | 👤 | 👤 | 👤 | 👤 | 👤 | 👤 | 👤 |
| **F04 · Bổ sung giờ công thủ công & Quét quên Check-out** | ✅ | ✅ | ✅ | ❌ | ❌ | ❌ | ❌ | ❌ |
| **PWA · Đồng thuận DSGVO, Đăng ký & Xóa khuôn mặt (`/biometrics/me`)** | 👤 | 👤 | 👤 | 👤 | 👤 | 👤 | 👤 | 👤 |
| **PWA · Xem hồ sơ sinh trắc (`biometric.read`)** | ✅ (chỉ xem) | ✅ | ✅ | ❌ | ❌ | ❌ | ❌ | ✅ Toàn bộ |
| **PWA · Duyệt / Từ chối / Thu hồi khuôn mặt (`biometric.review`)** | ❌ (`403`) | ✅ (trừ mình) | ✅ (trừ mình) | ❌ | ❌ | ❌ | ❌ | ✅ Toàn bộ (trừ mình) |
| **F05 · Duyệt công, Giải quyết ngoại lệ, Sửa giờ `≤ 60m`, Khóa kỳ** | ✅ | ✅ | ✅ (trừ mình) | 👤 Gửi đơn sửa | ❌ | ❌ | ❌ | ❌ |
| **F05 · Duyệt/Từ chối đơn sửa giờ `> 60m` (`HR_ESCALATED`)** | ✅ (trừ mình) | ✅ (trừ mình) | ❌ (`403`) | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F06 · Cấp số dư phép (`POST /balances`) & Ghi nghỉ ốm (`POST /sickness`)** | ❌ (`403`) | ✅ (trừ cấp cho mình) | ❌ (`403`) | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F06 · Duyệt đơn nghỉ phép & Xác nhận nghỉ bù** | ✅ (trừ mình) | ✅ (trừ mình) | ✅ (trừ mình) | 👤 Gửi/Hủy đơn | ❌ | ❌ | ❌ | ❌ |
| **F07 · Xem & Tính phụ cấp SFN (`allowance.read`, `allowance.write`)** | ✅ | ✅ | ❌ | 👤 Xem của mình | ✅ | ❌ | ❌ | ❌ |
| **F08 · Dashboard Tuân thủ & Export CSV (`compliance.read`)** | ✅ Đầy đủ | ✅ Đầy đủ | 🔒 Ẩn danh | ❌ | 🔒 Ẩn danh | ❌ | 🔒 Ẩn danh | ✅ Đầy đủ |
| **F08 · Xác nhận & Giải trình cảnh báo (`compliance.resolve`)** | ✅ | ✅ | ✅ (trừ mình) | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F08 · Ký đóng Blocker ArbZG (`compliance.signoff`)** | ✅ (trừ mình) | ✅ (trừ mình) | ❌ (`403`) | ❌ | ❌ | ❌ | ❌ | ❌ |

### 4.2. Năm Nguyên tắc Phân tách Nhiệm vụ Bắt buộc (SoD-01 → SoD-05)
1. **SOD-01:** Cấm gán đồng thời `PAYROLL_OFFICER` + `FINANCE_APPROVER` cho một tài khoản (`400 Bad Request`).
2. **SOD-02:** `SYSTEM_ADMIN` thuần không có `workforce.write`, không can thiệp hợp đồng/lương/nghỉ ốm/cấp phép và không tự duyệt sinh trắc (`biometric.review`).
3. **SOD-03 (4-Eyes):** Không vai trò nào được tự duyệt bảng công, tự xử lý ngoại lệ, tự duyệt/từ chối đơn sửa giờ, tự duyệt đổi ca, tự cấp/duyệt nghỉ phép, tự kích hoạt hồ sơ khuôn mặt, hoặc tự giải trình/ký đóng cảnh báo F08 của chính mình (`403 Forbidden`).
4. **SOD-04:** Không điều chuyển trực tiếp nhân viên sang chi nhánh thuộc Pháp nhân khác (`400 Bad Request`).
5. **SOD-05:** Không bổ nhiệm đồng thời 2 `RESTAURANT_MANAGER` chồng lấn ngày hiệu lực cho cùng 1 chi nhánh (`400 Bad Request`).

---

## 5. KỊCH BẢN KIỂM THỬ CHI TIẾT TOÀN HỆ THỐNG (F00 → F08 & PWA)

### F00 · Xác thực, MFA TOTP, Brute-force, Phiên & Kiểm toán

| Mã TC | Mục tiêu & Tài khoản | Các bước thực hiện | Kết quả mong đợi & Kiểm chứng DB |
| :--- | :--- | :--- | :--- |
| **TC-F00-01** | Đăng nhập chuẩn, Đổi ngôn ngữ `VI`/`DE`, Light/Dark (`employee@atelier.local`) | 1. Mở `http://127.0.0.1:5173`.<br>2. Đổi ngôn ngữ `VI` ↔ `DE`, bật/tắt Dark mode.<br>3. Đăng nhập `employee@atelier.local` / `Atelier!2026Demo`.<br>4. Kiểm tra `#security` và thu hồi phiên. | Vào thẳng workspace không qua MFA. Mọi nhãn UI đổi tức thì. Cookie `ATELIER_SESSION` HttpOnly được cấp; thu hồi phiên lập tức vô hiệu hóa request kế tiếp (`401`). |
| **TC-F00-02** | Bắt buộc MFA TOTP & Chặn replay OTP (`admin@atelier.local` hoặc `hr@atelier.local`) | 1. Đăng nhập tài khoản có role nhạy cảm (chưa xong bước TOTP).<br>2. Thử gọi `GET /api/v1/workforce/employees` từ DevTools.<br>3. Nhập mã TOTP hợp lệ, sau đó thử gửi lại chính mã TOTP đó ngay trong cùng chu kỳ 30s. | Bước 2 bị chặn **`403 Forbidden`** (chưa qua `MfaGate`). Bước 3: lần 1 qua MFA thành công (`200`), nhập lại cùng mã OTP bị chặn **OTP replay (`401`)**. Khi xoay secret MFA mới mà chưa verify mã mới, secret cũ vẫn giữ nguyên hiệu lực. |
| **TC-F00-03** | Khóa Brute-force 5 lần & Chống dò tài khoản (`anna.mueller` / email giả) | 1. Gửi sai mật khẩu 5 lần liên tiếp cho `anna.mueller@restaurant.example`.<br>2. Gửi tiếp lần 6 sai và 1 lần mật khẩu đúng khi đang bị khóa.<br>3. Thử đăng nhập với email không tồn tại. | Lần 5: `user_accounts.failures = 5`, `locked_until = now + 900s`. Từ lần 6 trong thời gian khóa: trả `401`, **không tăng `failures` > 5**. Email sai trả cùng thông báo chung (không lộ sự tồn tại tài khoản). |
| **TC-F00-04** | IAM Quản trị, `SOD-01`, Chống tự khóa Admin & Vô hiệu hóa User (`admin@restaurant.example`) | 1. Vào `#access`, tạo user gán cả `PAYROLL_OFFICER` + `FINANCE_APPROVER`.<br>2. Thử tắt `active` hoặc bỏ `SYSTEM_ADMIN` trên chính tài khoản `admin`.<br>3. Vô hiệu hóa một tài khoản đang đăng nhập ở trình duyệt khác -> kiểm tra `GET /api/v1/auth/me` ở trình duyệt kia. | Kết hợp Payroll+Finance bị chặn **`400` (`SOD-01`)**. Tự khóa/hạ cấp chính mình bị chặn **`400`**. Vô hiệu hóa user khác thu hồi mọi phiên đang sống ngay lập tức (`401`). |

---

### F01 · Pháp nhân, Chi nhánh, Địa điểm GPS Geofence & Điều chuyển

| Mã TC | Mục tiêu & Tài khoản | Các bước thực hiện | Kết quả mong đợi & Kiểm chứng DB |
| :--- | :--- | :--- | :--- |
| **TC-F01-01** | Tạo Pháp nhân (`SYSTEM_ADMIN`) vs Chặn `HR_OFFICER` thuần (`hr@atelier.local`) | 1. Dùng `admin` vào `#entities` tạo Pháp nhân mới (`AT-SOUTH-01`).<br>2. Dùng `hr@atelier.local` gọi `POST /api/v1/org/entities`. | Admin tạo thành công; `HR_OFFICER` thuần bị chặn **`403 Forbidden`**. |
| **TC-F01-02** | Cấu hình Tọa độ GPS & Chế độ Geofence trên Chi nhánh & Địa điểm (`admin` / `hr@atelier.local`) | 1. Mở `#branches` -> chọn `Demo Stuttgart Mitte` (`STU-01`) -> `Chỉnh sửa`.<br>2. Nhập `latitude`, `longitude`, `geofenceRadiusMeters` (`20..5000m`), `geofenceMode` (`WARN_ONLY` / `STRICT`).<br>3. Mở `Chi tiết` -> `Địa điểm làm việc`. | Lưu chuẩn vào bảng `branches` và `work_locations`; kiểm tra validate `radius < 20` bị chặn. Mục `Địa điểm làm việc` hiển thị nhãn `GPS 150m (WARN_ONLY)` rõ ràng cạnh `Service` và `Küche`. |
| **TC-F01-03** | Cô lập phạm vi Manager (`manager@atelier.local` / `tobias.hoffmann`) & `SOD-04` / `SOD-05` | 1. `tobias.hoffmann` (`KAR-01`) mở `#branches` & thử gọi API sửa chi nhánh hoặc xem `STU-01`.<br>2. `lukas.schneider` bổ nhiệm quản lý thứ 2 trùng ngày ở `STU-01` và điều chuyển `Anna Müller` sang `BER-01` (`DEMO-NORTH`). | Tobias chỉ thấy `KAR-01`, mọi thao tác ghi trả `403`. Bổ nhiệm trùng ngày trả **`400` (`SOD-05`)**. Điều chuyển xuyên pháp nhân trả **`400` (`SOD-04`)**. Điều chuyển nội bộ lưu snapshot `address_snapshot`, `state_code` trong `employee_assignments`. |

---

### F02 · Hồ sơ Nhân sự, Hợp đồng, MiLoG 2026, Minijob, Hạn chế & CSV Import

| Mã TC | Mục tiêu & Tài khoản | Các bước thực hiện | Kết quả mong đợi & Kiểm chứng DB |
| :--- | :--- | :--- | :--- |
| **TC-F02-01** | Tách biệt quyền Lương (`tobias.hoffmann` vs `lukas.schneider`) | `tobias.hoffmann` vào `#workforce` kiểm tra cột lương/hợp đồng và gọi `GET /api/v1/workforce/employees/6` hoặc `POST /api/v1/workforce/employees`. | Manager chỉ xem được danh sách nhân sự cơ bản chi nhánh mình quản lý; dữ liệu hợp đồng/lương ẩn sạch, gọi API ghi trả **`403 Forbidden`**. |
| **TC-F02-02** | MiLoG 2026 (`13,90 €/h`) & Trần Minijob 2026 (`603 €/tháng`) (`lukas.schneider`) | 1. Tạo/sửa lương theo giờ `13.89 EUR/h` -> đổi thành `13.90 EUR/h`.<br>2. Tạo hợp đồng `MINIJOB` lương `604 EUR/tháng` -> đổi thành `603 EUR/tháng`. | `13.89 €/h` bị chặn **`400` (MiLoG)**; `604 €/tháng` bị chặn **`400` (Minijob)**; giá trị hợp lệ lưu thành công `wage_rates.approval_status = 'APPROVED'`. |
| **TC-F02-03** | CSV Import Dry-Run vs Commit (`lukas.schneider`) | Nhập file CSV dùng dấu `;`, tên có dấu ngoặc kép `"Müller, Max"`, `weekly_hours = 37,5`, ngày `2020-01-01` (chưa có bậc MiLoG), và dòng nhiều lỗi cùng lúc ở chế độ **Chạy thử (`dryRun: true`)**, sau đó chạy bản sạch `dryRun: false`. | `dryRun: true` không ghi DB, báo đầy đủ tất cả lỗi trên cùng 1 dòng; `37,5` được quy đổi chuẩn `2250` phút/tuần. Commit thành công ghi `import_jobs` + `employees` + `employment_contracts`. |

---

### F03 · Mẫu ca, Xếp lịch tuần, Ca mở (Open Shifts), Luật Đức & Đổi ca

| Mã TC | Mục tiêu & Tài khoản | Các bước thực hiện | Kết quả mong đợi & Kiểm chứng DB |
| :--- | :--- | :--- | :--- |
| **TC-F03-01** | Quyền xem ca Nhân viên & Kiểm tra Luật Đức (`employee@atelier.local`, `lukas.schneider`) | 1. Nhân viên mở `#scheduling` xem ca `DRAFT` vs `PUBLISHED`.<br>2. Manager/HR xếp thử: **Sophie Fischer (`#4` MuSchG)** ca `14:00–20:30` hoặc Chủ nhật; **Felix Bauer (`#6` JArbSchG)** ca `05:30–13:30` hoặc `> 8h`; **Anna Müller (`#2`)** 2 ca liên tiếp cách `0h` hoặc ca `> 10h` / ca `6h05` nghỉ `0m`. | Nhân viên chỉ thấy ca `PUBLISHED` của chính mình. MuSchG ban đêm (`20:00–06:00`) / Chủ nhật trả `BLOCKER`. JArbSchG trước `06:00`/sau `22:00` trả `BLOCKER`. Hai ca nối sát trả **`400 REST_PERIOD_VIOLATION`** (`ArbZG §5 < 11h`). Ca `> 10h` bị chặn `BLOCKER`; `6h05` không nghỉ cảnh báo `WARNING` (`ArbZG §4`). |
| **TC-F03-02** | Ca mở (`OPEN` Shifts), Nhận ca (`Claim`), Công bố & Lịch sử sửa ca (`shift_revisions`) | 1. Quản lý tạo ca mở (`OPEN`, `employeeId = null`) gắn `workLocationId` và `shift_template.requiredHeadcount >= 2` -> Công bố.<br>2. Nhân viên cùng chi nhánh gửi yêu cầu **Nhận ca (`POST /open-shifts/{id}/claim`)**.<br>3. Quản lý duyệt claim và sửa giờ ca đã công bố (bắt buộc nhập `changeReason`). | Ca mở hiện thị trên sàn ca mở của đúng chi nhánh. Khi Quản lý duyệt claim, `shift_schedules.employee_id` được gán cho nhân viên và hủy các claim còn lại; mọi chỉnh sửa ca đã công bố ghi lịch sử bất biến vào `shift_revisions` + thông báo `notifications`. |
| **TC-F03-03** | Đổi ca (`Shift Swap`) & Kiểm tra hạn chế người nhận | Anna gửi đơn đổi ca cho Markus (`#3`) -> thử gửi trùng đơn cùng ca -> thử gửi sang Sophie (`#4` MuSchG) cho ca tối/Chủ nhật -> Lukas duyệt đơn hợp lệ. | Gửi trùng đơn trả `409`. Đổi sang nhân viên vi phạm `WorkRestriction` bị chặn khi kiểm tra/duyệt (`400`/`409`). Duyệt hợp lệ đổi chủ ca trong `shift_schedules`. |

---

### F04 · Chấm công Live Berlin, Nghỉ giải lao, Quét quên Check-out & Bổ sung thủ công

| Mã TC | Mục tiêu & Tài khoản | Các bước thực hiện | Kết quả mong đợi & Kiểm chứng DB |
| :--- | :--- | :--- | :--- |
| **TC-F04-01** | Check-in/Check-out Berlin, Ca qua đêm & Nghỉ `< 60s` (`anna.mueller` / `markus.weber`) | 1. Vào `#attendance` kiểm tra đồng hồ `Europe/Berlin`.<br>2. Check-in -> Bắt đầu nghỉ -> đợi `< 60s` -> Kết thúc nghỉ -> Check-out.<br>3. Kiểm tra ca check-in trước `00:00` khi đồng hồ qua ngày mới. | Thời gian nghỉ `< 60s` ghi `0` phút (không làm tròn sai). Ca qua nửa đêm giữ nguyên trạng thái `isCheckedIn = true` để Check-out khớp timesheet cũ. |
| **TC-F04-02** | Chống trùng `AC09 UUID`, Quét thiếu Check-out & Nhập công thủ công (`manager@atelier.local`) | 1. Gửi 2 request `/check-in` giống hệt `clientRequestId`, rồi dùng chính `clientRequestId` đó gửi sang `/check-out`.<br>2. Chạy `Kiểm tra thiếu Check-out` (`POST /scan-missing-checkouts`) với ca mở quá `4h` sau `plannedEndUtc` (hoặc `12h` sau check-in).<br>3. Nhập công thủ công (`manual-entry`) ca `7h` nghỉ `0m`, và thử nhập vào ngày đã khóa kỳ. | Gửi lại cùng `clientRequestId` & cùng loại thao tác trả về **`200 OK` đúng `timesheetId` cũ** (idempotent, không tạo bản ghi thứ 2); dùng sai nhân viên hoặc khác thao tác (`/check-out`) trên cùng UUID bị chặn **`409 Conflict`**. Quét missing check-out tự sinh ngoại lệ `MISSING_CHECK_OUT` (`CRITICAL`). Nhập vào ngày đã khóa kỳ trả `409`; ca `7h` nghỉ `0m` tự sinh `INSUFFICIENT_BREAK`. |

---

### PWA · Employee PWA: Khuôn mặt 128D, Liveness, GPS Geofencing, DSGVO Art. 9 & Offline Sync

| Mã TC | Mục tiêu & Điều kiện | Các bước thực hiện | Kết quả mong đợi & Kiểm chứng DB |
| :--- | :--- | :--- | :--- |
| **TC-PWA-01** | Hạ tầng PWA, Manifest, Service Worker & Mô hình Offline | 1. Mở trình duyệt tới `http://127.0.0.1:5173` (bản `vite preview`).<br>2. Kiểm tra `/manifest.webmanifest`, `/sw.js`, `/models/face_recognition_model-weights_manifest.json` trong DevTools Network / Application.<br>3. Kiểm tra Responsive Desktop (`1440×900`) vs Mobile (`390×844`). | Tất cả trả HTTP `200 OK`; Service Worker precache 28 tài nguyên (gồm 6 file model AI trong `public/models/`). Ở `1440×900` thanh `.pwa-bottom-nav` **ẩn** (không che nút `Đăng xuất`); ở `390×844` thanh 5 nút `.pwa-bottom-nav` cố định dưới đáy, badge Geofence xuống dòng gọn trong thẻ, `0` tràn ngang (`overflow-x`). |
| **TC-PWA-02** | Quy trình DSGVO Art. 9: Đồng thuận, Đăng ký 3 mẫu + Liveness & SoD kích hoạt (`employee@atelier.local` + `manager@atelier.local`) | 1. Nhân viên vào `#attendance` -> tab **`Khuôn mặt & DSGVO`**.<br>2. Thử đăng ký trước khi đồng ý DSGVO Art. 9 -> bấm **`Tôi đồng ý... (DSGVO Art. 9)`** -> cấp quyền Camera, chớp mắt/xoay nhẹ đầu chụp 3 khung mẫu (`livenessVerified = true`).<br>3. Dùng Quản lý/HR (`manager@atelier.local`) mở tab **`Duyệt sinh trắc (DSGVO)`** duyệt kích hoạt (và thử tự duyệt hồ sơ chính mình với tài khoản có employeeId).<br>4. Nhân viên bấm nút **`Xóa dữ liệu khuôn mặt & Rút đồng thuận (DSGVO Art. 17)`**. | Chưa đồng ý hoặc `livenessVerified = false` bị chặn (`409`/`400`). Đăng ký xong trạng thái `PENDING_APPROVAL`, chỉ lưu 128 số thực chuẩn hóa trong `employee_face_profiles.embedding_json` (tuyệt đối không lưu ảnh). Quản lý duyệt chuyển `ACTIVE`; cố tự duyệt bị chặn **`403 SoD`**. Rút đồng thuận (`DELETE /me`) xóa trắng `embedding_json = NULL`, chuyển `status = 'REVOKED'`, `consent_granted = 0`. |
| **TC-PWA-03** | Chấm công Khuôn mặt 128D + GPS `WARN_ONLY` vs `STRICT` + ArbZG Fallback | 1. Đứng trong bán kính `150m` (`48.7784, 9.1800`), bật khuôn mặt đã `ACTIVE` -> Check-in qua modal **`Check-in Khuôn mặt & GPS`**.<br>2. Gửi Check-out ngoài vùng (`OUT_OF_RANGE`) hoặc sai khuôn mặt (`MISMATCH`) hoặc dùng chế độ dự phòng khi tắt camera/tắt đồng ý sinh trắc dưới **`WARN_ONLY`**.<br>3. Đổi chi nhánh hoặc địa điểm sang chế độ **`STRICT`**, thử Check-in ngoài vùng `> 150m` hoặc thiếu GPS (`> 300m` sai số). | Trong vùng & khớp mặt (`distance <= 0.55`): `checkin_geofence_status = 'IN_RANGE'`, `checkin_face_status = 'MATCHED'`, `checkin_face_score >= 0.45`. Under `WARN_ONLY` / Fallback: vẫn ghi nhận giờ công ArbZG đồng thời gắn ngoại lệ `GEOFENCE_OUT_OF_RANGE` / `FACE_VERIFICATION_FAILED` / `BIOMETRIC_FALLBACK` để hậu kiểm ở F05. Under **`STRICT`** (trực tuyến): trả **`403 Forbidden`**, chặn chấm công. |
| **TC-PWA-04** | Chấm công Ngoại tuyến (PWA Offline Queue) & Đồng bộ Idempotent | 1. Tắt mạng (DevTools → Network: **Offline**) trong `#attendance`.<br>2. Thực hiện Check-in (GPS + vector 128D trích xuất cục bộ không cần server).<br>3. Kiểm tra `localStorage["atelier_offline_punches"]`, bật lại mạng (Online) hoặc bấm **`Đồng bộ ngay`**. | Khi mất mạng, lượt chấm công lưu an toàn vào `atelier_offline_punches` kèm `clientRequestId` UUID và `clientEventTimeUtc`. Khi có mạng lại, tự động replay với `isOfflineSync = true`; nếu lệch `> 5 phút` so với giờ server sinh cảnh báo `OFFLINE_SYNC`; gửi quá hạn `> 7 ngày` bị chặn `409`. |

---

### F05 · Đối soát giờ công, Đơn điều chỉnh leo thang HR & Khóa kỳ

| Mã TC | Mục tiêu & Tài khoản | Các bước thực hiện | Kết quả mong đợi & Kiểm chứng DB |
| :--- | :--- | :--- | :--- |
| **TC-F05-01** | Cô lập chi nhánh, `SOD-03` & Giải quyết ngoại lệ trước khi duyệt (`tobias.hoffmann`, `felix.bauer`) | 1. `tobias.hoffmann` (`KAR-01`) mở `#reconciliation`, kiểm tra dữ liệu `STU-01` không xuất hiện.<br>2. Tobias thử tự duyệt timesheet/đơn sửa giờ của chính mình.<br>3. Thử bấm **Duyệt** trên timesheet còn ngoại lệ `OPEN` -> giải quyết ngoại lệ -> duyệt. | Tuyệt đối không lộ chi nhánh khác. Tự duyệt bị chặn nút trên UI và **`403 SoD`** ở Backend. Còn ngoại lệ `OPEN` không cho duyệt trực tiếp; sau khi giải quyết mới duyệt được `status = 'APPROVED'`. Bảng Đối soát hiển thị đầy đủ nhãn khoảng cách GPS (`24m IN_RANGE` / `OUT_OF_RANGE`) và điểm Face (`MATCHED 96%`). |
| **TC-F05-02** | Phân luồng Đơn sửa giờ `≤ 60m` vs `> 60m` (`HR_ESCALATED`), Sync Break & Khóa kỳ | 1. Nhân viên gửi đơn sửa giờ lệch `≤ 60m` (`PENDING`) và đơn lệch `> 60m` (`HR_ESCALATED`, sửa nghỉ thành `30m`).<br>2. Manager (`tobias.hoffmann`) thử duyệt đơn `> 60m`.<br>3. HR (`admin` / `hr@atelier.local`) duyệt đơn `> 60m`.<br>4. Thử khóa kỳ khi còn bảng công chưa duyệt -> duyệt hết -> Khóa kỳ (`lock-period`). | Manager duyệt được `≤ 60m`, bị chặn **`403`** trên `HR_ESCALATED`. HR duyệt xong cập nhật `attendance_adjustments`, đồng bộ lại `break_records` thành `30m` và đánh dấu `recalculation_required = 1`. Khóa kỳ khi còn chờ trả `409`; khóa thành công đặt `is_locked = 1`. |

---

### F06 · Nghỉ phép năm (nửa ngày, hoàn phép 2 bước), Nghỉ ốm eAU & Nghỉ bù ArbZG §11

| Mã TC | Mục tiêu & Tài khoản | Các bước thực hiện | Kết quả mong đợi & Kiểm chứng DB |
| :--- | :--- | :--- | :--- |
| **TC-F06-01** | Cấp phép BUrlG §7(3), Đơn nửa ngày (`HALF_DAY`) & Hủy đơn hoàn phép (`hr@atelier.local` + `anna.mueller`) | 1. Manager (`tobias`) thử cấp số dư phép.<br>2. HR (`lukas`) cấp 20 ngày + 5 ngày chuyển tiếp (hết hạn `31/03`).<br>3. Nhân viên xin nghỉ 22 ngày trong tháng 6 (> 31/03), sau đó gửi đơn **nửa ngày (`0.5` ngày)** hợp lệ -> HR duyệt -> Nhân viên bấm **Xin hủy đơn** -> Quản lý/HR duyệt hủy. | Manager bị chặn **`403`** khi cấp phép. Xin vượt phần phép còn lại sau 31/03 bị chặn **`409`**. Đơn nửa ngày trừ đúng `0.5` vào `used_days`. Duyệt hủy hoàn trả lại đúng số ngày về `remaining_days`. Nhân viên không thể tự duyệt đơn của mình (`403 SoD`). |
| **TC-F06-02** | Nghỉ ốm eAU EntgFG, `CHILD_SICK` & Nghỉ bù ArbZG §11 | 1. HR ghi nghỉ ốm 3 ngày cho Markus (`#3`) vs nghỉ chăm con ốm (`CHILD_SICK`).<br>2. Nhân viên khác hoặc Manager (`tobias`) thử gọi `GET /api/v1/leaves/sickness` xem hồ sơ Markus.<br>3. Duyệt ca làm Chủ nhật (`+14d`) / Ngày lễ (`+56d`) -> xác nhận ngày nghỉ bù (`fulfill`) hợp lệ và thử chọn trùng ngày lễ/ca/quá hạn. | `ENTGFG` >4 tuần hưởng `100%`; `CHILD_SICK` hưởng `0%`. Manager không có `workforce.write` không xem được bệnh án người khác. Ngày nghỉ bù chọn trùng ngày lễ/ca/quá hạn hoặc Chủ nhật bị chặn **`409`**; ngày hợp lệ chuyển `COMPLETED`. |

---

### F07 · Ngày lễ 16 Bang, Phiên bản Chính sách & Phụ cấp SFN (§3b EStG / §1 SvEV)

| Mã TC | Mục tiêu & Tài khoản | Các bước thực hiện | Kết quả mong đợi & Kiểm chứng DB |
| :--- | :--- | :--- | :--- |
| **TC-F07-01** | Ngày lễ 16 Bang (`BER-01` vs `STU-01`) & Chính sách phụ cấp phiên bản (`lukas`, `daniel`, `tobias`) | 1. `tobias.hoffmann` (`RESTAURANT_MANAGER`) thử gọi `/api/v1/allowances/branch-summary` hoặc `/calculate/{id}`.<br>2. Kiểm tra `/allowances/holidays` của bang `BE` vs `BW`.<br>3. Mở tab **Chính sách phụ cấp (`#allowances`)** kiểm tra quy tắc xếp chồng (`ADDITIVE`, `MAX_RATE_ONLY`) theo khoảng ngày hiệu lực `validFrom..validTo`. | `RESTAURANT_MANAGER` và `EMPLOYEE` bị chặn **`403`** ở báo cáo tổng hợp và API tính toán. `BE` trả `10` ngày lễ (có `08/03`); `BW` trả `12` ngày lễ. |
| **TC-F07-02** | Time Splitting qua đêm CN, Trần `50 €/h` (§3b EStG) & `25 €/h` (§1 SvEV) | Sử dụng nhân viên lương **`60,00 €/h`** có bảng công `APPROVED` (chưa khóa) làm Chủ nhật `22:00 → 05:00` Berlin, nghỉ `01:00–01:30`: bấm **Xem phân đoạn** (`GET`, chưa ghi DB) -> bấm **Tính & Lưu SFN** (`POST`) -> thử tính khi bảng công chưa duyệt hoặc đã khóa kỳ (`is_locked = 1`). | Hệ thống băm đúng 4 đoạn sạch khoảng nghỉ (`22:00–00:00` `75%`, `00:00–01:00` `90%`, `01:30–04:00` `90%`, `04:00–05:00` `25%`). Tổng thực trả **`294,00 €`**, miễn thuế §3b (trần `50€`) = **`245,00 €`**, chịu thuế = **`49,00 €`**, miễn BHXH §1 SvEV (trần `25€`) = **`122,50 €`**. Reset `recalculation_required = 0`. Ca chưa duyệt/đã khóa bị chặn **`409`**. |

---

### F08 · Giám sát Tuân thủ Thời giờ Làm việc, Nhóm bảo vệ & Sign-off không xóa lịch sử

| Mã TC | Mục tiêu & Tài khoản | Các bước thực hiện | Kết quả mong đợi & Kiểm chứng DB |
| :--- | :--- | :--- | :--- |
| **TC-F08-01** | Quét giới hạn ngày/bình quân & Ngoại lệ nhà hàng `10h` (`manager@atelier.local`, `hr@atelier.local`) | 1. Vào `#compliance`, bấm **Quét tuân thủ**.<br>2. Kiểm tra chỉ số trung bình giờ/ngày trong kỳ bình quân (F08.01) và cảnh báo nghỉ giữa 2 ca `< 11h` vs `< 10h` khi bật `restaurantRestExceptionEnabled` trên Pháp nhân (F08.02). | Tách rõ cảnh báo dự kiến khi xếp ca (`SCHEDULING`) và phát sinh từ chấm công thực tế (`ATTENDANCE`). Khi Pháp nhân bật ngoại lệ nhà hàng `10h`, nghỉ từ `10h..11h` tạo nhắc nghĩa vụ bù nghỉ thay vì vi phạm đỏ cứng `BLOCKER`. |
| **TC-F08-02** | Theo dõi Chủ nhật/Ngày lễ & Bảo mật Nhóm đặc biệt F08.04 (`manager` vs `hr`/`dpo`) | 1. Kiểm tra bảng Theo dõi Chủ nhật nghỉ/năm (`minFreeSundaysPerYear`) và hạn nghỉ bù.<br>2. So sánh dòng cảnh báo của nhân viên **Sophie Fischer (`#4` MuSchG)** hoặc **Felix Bauer (`#6` JArbSchG)** khi đăng nhập **Manager (`manager@atelier.local`)** vs **HR/DPO (`admin@atelier.local`)**. | Manager chỉ thấy thông báo **ẩn danh / masked** (*không* lộ thông tin thai sản hay tình trạng nhạy cảm cá nhân). HR/DPO/Admin thấy đầy đủ căn cứ pháp lý để giải quyết. |
| **TC-F08-03** | Vòng đời cảnh báo F08.05 (Acknowledge → Justify → Sign-off), SoD & Export CSV đa chi nhánh | 1. Quản lý bấm **Xác nhận (`Acknowledge`)** -> **Giải trình (`Justify`)** kèm bằng chứng (`evidenceUrl`).<br>2. Quản lý thử bấm **Ký đóng (`Sign-off`)** một cảnh báo `BLOCKER`.<br>3. HR/Admin ký đóng `Sign-off` -> kiểm tra **Lịch sử xử lý (`history`)** -> bấm **Xuất báo cáo CSV (`GET /compliance/export`)**. | Quản lý bị chặn **`403`** khi cố tự ký đóng `Sign-off` (`compliance.signoff` chỉ của `HR_OFFICER` / `SYSTEM_ADMIN`); không thể sửa giờ công hay xóa bản ghi gốc. Mọi bước ghi bất biến vào `compliance_resolution_history`. Export CSV trả đúng dữ liệu trong phạm vi quyền. |

---

## 6. BỘ TRUY VẤN ĐỐI SOÁT TRỰC TIẾP TRONG MYSQL WORKBENCH

Mở **MySQL Workbench** → kết nối `localhost:3306` → chạy truy vấn sau để đối soát dữ liệu thật sau mỗi phiên kiểm thử:

```sql
USE restaurant_hr_payroll_management;

-- 1. Tài khoản, khóa đăng nhập, MFA và nhật ký kiểm toán (F00)
SELECT id, email, roles, legal_entity_ids, branch_ids, CAST(mfa_enabled AS UNSIGNED) AS mfa, CAST(active AS UNSIGNED) AS active, failures, locked_until
FROM user_accounts;
SELECT created_at, actor_id, actor_name, action, target, branch_id, detail
FROM audit_events ORDER BY created_at DESC LIMIT 30;

-- 2. Chi nhánh, Địa điểm làm việc & Tọa độ GPS Geofence (F01 + PWA)
SELECT id, code, name, state_code, city, latitude, longitude, geofence_radius_meters, geofence_mode
FROM branches ORDER BY id;
SELECT id, branch_id, name, state_code, latitude, longitude, geofence_radius_meters, geofence_mode
FROM work_locations ORDER BY branch_id, id;

-- 3. Hồ sơ Sinh trắc Khuôn mặt DSGVO Art. 9 (PWA)
SELECT profile_id, employee_id, status, consent_granted, consent_version,
       consent_granted_at_utc, consent_revoked_at_utc, sample_count,
       LENGTH(embedding_json) AS vector_chars, reviewed_by_user_id, reviewed_at_utc
FROM employee_face_profiles;

-- 4. Sự kiện chấm công, Bảng công kèm kết quả GPS & Face (F04 + PWA)
SELECT event_id, employee_id, event_type, source, is_offline_sync, client_request_id,
       geofence_distance_meters, geofence_status, face_verification_status, face_match_score, liveness_verified, fallback_reason
FROM attendance_events ORDER BY event_id DESC LIMIT 20;

SELECT timesheet_id, employee_id, branch_id, work_date, worked_minutes, status, has_exception, is_locked,
       checkin_distance_meters, checkin_geofence_status, checkin_face_status, checkin_face_score, checkin_liveness_verified,
       checkout_distance_meters, checkout_geofence_status, checkout_face_status
FROM attendance_timesheets ORDER BY timesheet_id DESC LIMIT 20;

-- 5. Ngoại lệ chấm công, Đơn sửa giờ & Lịch sử sửa (F05)
SELECT exception_id, timesheet_id, employee_id, exception_type, severity, status, resolved_by_user_id
FROM attendance_exceptions ORDER BY exception_id DESC LIMIT 20;
SELECT request_id, timesheet_id, employee_id, delta_minutes, requires_hr_escalation, status, decided_by_user_id
FROM attendance_change_requests ORDER BY request_id DESC LIMIT 20;

-- 6. Phép năm, Nghỉ ốm & Nghỉ bù (F06)
SELECT b.balance_id, b.employee_id, lt.leave_code, b.leave_year, b.entitled_days, b.used_days, b.carried_days, b.remaining_days, b.expiry_date
FROM leave_balances b JOIN leave_types lt ON b.leave_type_id = lt.leave_type_id;
SELECT leave_request_id, employee_id, start_date, end_date, requested_days, status, reviewed_by_user_id
FROM leave_requests ORDER BY leave_request_id DESC LIMIT 20;
SELECT rest_id, employee_id, related_work_date, rest_date, deadline_date, rest_kind, status
FROM compensatory_rest_days ORDER BY rest_id DESC LIMIT 20;

-- 7. Phụ cấp SFN & Tuân thủ F08
SELECT timesheet_id, calculation_id, allowance_code, base_wage_eur, rate_percent, paid_amount_eur,
       tax_exempt_amount_eur, taxable_amount_eur, social_insurance_exempt_amount_eur
FROM allowance_calculations ORDER BY calculation_id DESC LIMIT 20;

SELECT incident_id, employee_id, branch_id, source_phase, rule_code, severity, status, resolution_outcome, resolved_by_user_id
FROM compliance_incidents ORDER BY incident_id DESC LIMIT 20;
SELECT history_id, incident_id, action_type, previous_status, new_status, actor_user_id, actor_role, created_at_utc
FROM compliance_resolution_history ORDER BY history_id DESC LIMIT 20;
```

---

## 7. KIỂM THỬ THỰC TẾ TRÊN THIẾT BỊ DI ĐỘNG & ĐIỀU KIỆN HTTPS/PWA

Để test Camera thật (`getUserMedia`), GPS thật trên điện thoại (iOS/Android) và nút **Cài đặt ứng dụng (Add to Home Screen)**:
1. **Ngữ cảnh bảo mật bắt buộc (Secure Context):** Trình duyệt di động chỉ cấp quyền Camera/GPS/Service Worker khi chạy qua **`https://`** (hoặc `http://localhost` / `http://127.0.0.1` khi debug USB qua Chrome DevTools Remote Debugging). Truy cập IP LAN dạng `http://192.168.x.x:5173` sẽ bị trình duyệt chặn Camera & GPS -> cần bọc reverse proxy TLS (Caddy / Nginx / Cloudflare Tunnel / mkcert HTTPS) trỏ về `127.0.0.1:5173`.
2. **Android (Chrome):** Truy cập URL HTTPS -> đợi banner **`Cài đặt App (PWA)`** hoặc menu Chrome → *Cài đặt ứng dụng* -> mở app từ màn hình chính (chế độ `standalone`), test bật/tắt Chế độ máy bay để kiểm tra Service Worker tải UI + 6 file model `/models/*` offline và hàng đợi chấm công `atelier_offline_punches`.
3. **iPhone (Safari):** Mở bằng Safari → chạm nút **Chia sẻ (Share)** → **Thêm vào Màn hình chính** -> mở icon **Atelier** -> kiểm tra `viewport-fit=cover`, không tràn ngang và cấp quyền Camera + Vị trí chính xác (Precise Location).

---

## 8. BẢNG CHECKLIST NGHIỆM THU TỔNG THỂ (SIGN-OFF)

| Nhóm kiểm thử | Mã kịch bản | Hạng mục trọng tâm | Kết quả tự động / Browser | Nghiệm thu thủ công |
| :--- | :---: | :--- | :---: | :---: |
| **Baseline CI** | — | `mvnw clean test` (`52/52`), `oxlint` (`0/0`), Vitest (`30/30`), VitePWA build (`28` entries), MySQL `ddl-auto=validate` | `[x] Đạt` | `[ ] Đạt` |
| **F00 · Auth/IAM** | `TC-F00-01..04` | MFA bắt buộc 6 vai trò, anti-replay TOTP, brute-force `5/900s`, `SOD-01`, vô hiệu hóa user thu hồi phiên | `[x] Đạt` | `[ ] Đạt` |
| **F01 · Org & GPS** | `TC-F01-01..03` | Tạo Entity (`SYSTEM_ADMIN`), tọa độ/Geofence Chi nhánh & Địa điểm, cô lập Manager, `SOD-04`/`SOD-05` | `[x] Đạt` | `[ ] Đạt` |
| **F02 · Workforce** | `TC-F02-01..03` | Ẩn lương với Manager (`SOD-02`), MiLoG `13,90€`, Minijob `603€`, CSV Dry-Run `;` & đa lỗi | `[x] Đạt` | `[ ] Đạt` |
| **F03 · Scheduling** | `TC-F03-01..03` | Ca mở `OPEN` & Claim, `MuSchG`/`JArbSchG`/`ArbZG §3-§5`, `shift_revisions`, đổi ca + notifications | `[x] Đạt` | `[ ] Đạt` |
| **F04 · Attendance** | `TC-F04-01..02` | Berlin live, nghỉ `<60s`, ca qua đêm, idempotency UUID, `scan-missing-checkouts`, manual-entry | `[x] Đạt` | `[ ] Đạt` |
| **PWA · Face & GPS** | `TC-PWA-01..04` | Manifest + SW + 6 model weights, mobile `390×844` `.pwa-bottom-nav` & wrap badge, DSGVO Art. 9/17, 128D + Liveness, `WARN_ONLY` vs `STRICT` (`403`), Offline Replay | `[x] Đạt` | `[ ] Đạt` *(Cần test camera/GPS thật trên HTTPS mobile)* |
| **F05 · Reconciliation** | `TC-F05-01..02` | Cô lập chi nhánh, `SOD-03`, duyệt ngoại lệ trước duyệt công, leo thang `>60m`, đồng bộ break & khóa kỳ | `[x] Đạt` | `[ ] Đạt` |
| **F06 · Leave & eAU** | `TC-F06-01..02` | Cấp phép BUrlG (`31/03`), đơn nửa ngày, hủy hoàn phép 2 bước, eAU (`100%` vs `0%`), nghỉ bù `14d`/`56d` | `[x] Đạt` | `[ ] Đạt` |
| **F07 · Allowances** | `TC-F07-01..02` | 16 bang (`BE` vs `BW`), chính sách xếp chồng, Time Splitting qua đêm CN, trần `50€`/`25€`, reset `recalculation_required` | `[x] Đạt` | `[ ] Đạt` |
| **F08 · Compliance** | `TC-F08-01..03` | F08.01–06: kỳ bình quân, ngoại lệ nhà hàng `10h`, Chủ nhật nghỉ/năm, ẩn danh nhóm nhạy cảm, Acknowledge→Justify→Signoff không xóa lịch sử, Export CSV | `[x] Đạt` | `[ ] Đạt` |
