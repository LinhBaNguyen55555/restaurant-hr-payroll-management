# HƯỚNG DẪN & KỊCH BẢN KIỂM THỬ CHI TIẾT (F00 → F07)

**Hệ thống:** Quản trị Nhân sự, Xếp ca, Chấm công & Phụ cấp Nhà hàng — **Atelier Gastronomie (Đặc tả DT06)**  
**Cơ sở dữ liệu thực tế:** MySQL 8 — Schema `restaurant_hr_payroll_management` (kết nối trực tiếp **MySQL Workbench**, Hibernate `ddl-auto=validate`)  
**Tham chiếu nhanh ma trận tổng hợp:** Xem thêm [KICH_BAN_KIEM_THU_TOAN_BO_HE_THONG.md](KICH_BAN_KIEM_THU_TOAN_BO_HE_THONG.md)  
> 📘 **Bản mới nhất (F00 → F08 + Employee PWA Khuôn mặt 128D, Liveness & GPS Geofencing):** Xem tài liệu hợp nhất tại [HUONG_DAN_KIEM_THU_TOAN_DIEN.md](HUONG_DAN_KIEM_THU_TOAN_DIEN.md).

---

## MỤC LỤC
1. [Khởi chạy hệ thống & Kiểm thử tự động (Baseline)](#1-khởi-chạy-hệ-thống--kiểm-thử-tự-động-baseline)
2. [Bản đồ Tài khoản & Dữ liệu mẫu Thực tế trong MySQL Workbench](#2-bản-đồ-tài-khoản--dữ-liệu-mẫu-thực-tế-trong-mysql-workbench)
3. [Phân quyền Chi tiết: Ai được làm gì & Không được làm gì](#3-phân-quyền-chi-tiết-ai-được-làm-gì--không-được-làm-gì)
   - [3.1. Ma trận 8 Vai trò RBAC × F00–F07](#31-ma-trận-8-vai-trò-rbac--f00f07)
   - [3.2. Cô lập Phạm vi & 5 Nguyên tắc Phân tách Nhiệm vụ (SoD)](#32-cô-lập-phạm-vi--5-nguyên-tắc-phân-tách-nhiệm-vụ-sod)
4. [Kịch bản Kiểm thử Chi tiết Từng Bước (F00 → F07)](#4-kịch-bản-kiểm-thử-chi-tiết-từng-bước-f00--f07)
   - [F00 · Xác thực, MFA TOTP, Phiên làm việc, IAM & Kiểm toán](#f00--xác-thực-mfa-phiên-làm-việc-iam--kiểm-toán)
   - [F01 · Pháp nhân, Chi nhánh, Địa điểm làm việc & Điều chuyển](#f01--pháp-nhân-chi-nhánh-địa-điểm-làm-việc--điều-chuyển)
   - [F02 · Hồ sơ Nhân sự, Hợp đồng, Lương MiLoG 2026, Hạn chế & CSV Import](#f02--hồ-sơ-nhân-sự-hợp-đồng-lương-milog-2026-hạn-chế--csv-import)
   - [F03 · Mẫu ca, Xếp lịch tuần, Luật lao động Đức & Đổi ca](#f03--mẫu-ca-xếp-lịch-tuần-luật-lao-động-đức--đổi-ca)
   - [F04 · Chấm công trực tiếp, Nghỉ giải lao & Bổ sung giờ công thủ công](#f04--chấm-công-trực-tiếp-nghỉ-giải-lao--bổ-sung-giờ-công-thủ-công)
   - [F05 · Đối soát giờ công, Đơn điều chỉnh leo thang & Khóa kỳ](#f05--đối-soát-giờ-công-đơn-điều-chỉnh-leo-thang--khóa-kỳ)
   - [F06 · Nghỉ phép năm BUrlG, Nghỉ ốm eAU (EntgFG) & Nghỉ bù ArbZG §11](#f06--nghỉ-phép-năm-burlg-nghỉ-ốm-eau-entgfg--nghỉ-bù-arbzg-11)
   - [F07 · Ngày lễ theo bang & Phụ cấp SFN (§3b EStG / §1 SvEV)](#f07--ngày-lễ-theo-bang--phụ-cấp-sfn-3b-estg--1-svev)
5. [Bảng Kiểm Nghiệm Thu Toàn Bộ Hệ Thống](#5-bảng-kiểm-nghiệm-thu-toàn-bộ-hệ-thống)

---

## 1. KHỞI CHẠY HỆ THỐNG & KIỂM THỬ TỰ ĐỘNG (BASELINE)

### 1.1. Điều kiện tiên quyết
1. Service Windows **`MySQL80`** đang chạy tại cổng `3306` và chứa schema **`restaurant_hr_payroll_management`** (khớp `backend/src/main/resources/db/mysql/baseline.sql`).
2. File cấu hình `backend/.env` đã thiết lập biến kết nối tới `jdbc:mysql://localhost:3306/restaurant_hr_payroll_management`.
3. Đã cài **JDK 27** (`C:\Program Files\Java\jdk-27` hoặc `JAVA_HOME`) và **Node.js / npm**.

### 1.2. Khởi chạy trên Windows
Mở PowerShell tại thư mục gốc dự án và chạy:

```powershell
.\Start-Atelier.ps1
```

Hoặc mở 2 cửa sổ riêng để theo dõi trực tiếp log Backend và Frontend:
- **Backend (`http://127.0.0.1:8080`):**
  ```powershell
  $env:JAVA_HOME = 'C:\Program Files\Java\jdk-27'
  cd backend
  .\mvnw.cmd spring-boot:run
  ```
- **Frontend (`http://127.0.0.1:5173`):**
  ```powershell
  cd frontend
  npm.cmd run dev
  ```

Kiểm tra nhanh trạng thái máy chủ trước khi test:
```powershell
Invoke-RestMethod http://127.0.0.1:8080/api/v1/health
```

### 1.3. Chạy bộ kiểm thử tự động (Regression Tests)
Thực thi 4 lệnh dưới đây (dùng `npm.cmd` trên PowerShell Windows để tránh lỗi ExecutionPolicy của `npm.ps1`) để xác nhận nền tảng code & cấu trúc đạt chuẩn trước khi test tay:

```powershell
# 1. Backend JUnit (44 test cases cho toàn hệ thống)
cd backend
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-27'
.\mvnw.cmd test

# 2. Frontend Unit / Flow Tests (6 files · 22 test cases) + Lint + Production Build
cd ..\frontend
npm.cmd run test
npm.cmd run lint
npm.cmd run build
```

| Hạng mục | Lệnh chạy | Kết quả chuẩn |
| :--- | :--- | :--- |
| Backend Tests | `.\mvnw.cmd test` | **44 / 44 passed**, 0 failures, 0 skipped |
| Frontend Vitest | `npm.cmd run test` | **6 test files / 22 tests passed** |
| Frontend Oxlint | `npm.cmd run lint` | **0 warnings, 0 errors** |
| TypeScript + Vite Build | `npm.cmd run build` | `tsc -b && vite build` thành công |

### 1.4. Kết nối MySQL Workbench để đối soát trực tiếp
Mở **MySQL Workbench** → kết nối `localhost:3306` → mở tab Query mới và cố định schema mặc định:

```sql
USE restaurant_hr_payroll_management;
```

Kiểm tra nhanh dữ liệu nền trước khi bắt đầu kiểm thử:

```sql
SELECT id, code, name, active FROM legal_entities;
SELECT id, code, name, legal_entity_id, state_code, city, active FROM branches ORDER BY id;
SELECT id, email, name, roles, legal_entity_ids, branch_ids, employee_id, mfa_enabled, active, failures, locked_until FROM user_accounts;
```

---

## 2. BẢN ĐỒ TÀI KHOẢN & DỮ LIỆU MẪU THỰC TẾ TRONG MYSQL WORKBENCH

> ⚠️ **Lưu ý cực kỳ quan trọng về mật khẩu & phạm vi dữ liệu:**
> - **Nhóm tài khoản demo `@atelier.local`** (`demo-admin`, `demo-hr`, `demo-mgr`, `demo-emp`) sử dụng mật khẩu demo mặc định **`Atelier!2026Demo`** (hiển thị sẵn dưới form đăng nhập).
> - **Nhóm tài khoản nghiệp vụ `@restaurant.example`** trong DB `restaurant_hr_payroll_management` sử dụng mật khẩu đã khởi tạo khi seed MySQL; nếu không nhớ mật khẩu, dùng tài khoản **`admin@restaurant.example`** vào **`Tài khoản & Phân quyền` (`#access`)** → bấm tạo liên kết đặt lại mật khẩu 1 lần (`POST /api/v1/iam/users/{id}/reset-link`).
> - **Tài khoản kết hợp nhiều role (`admin`, `lukas.schneider`):** Do được gán đồng thời nhiều vai trò nên có hợp quyền của các vai trò đó. Khi test **những gì một vai trò đơn lẻ KHÔNG được làm**, bắt buộc dùng đúng tài khoản chỉ giữ 1 vai trò (ví dụ: `tobias.hoffmann` là `RESTAURANT_MANAGER` thuần, `demo-hr` là `HR_OFFICER` thuần, `anna.mueller` là `EMPLOYEE` thuần) hoặc tạo tài khoản test mới từ `#access`.

### 2.1. Bảng tài khoản nghiệp vụ thực tế trong MySQL

| ID User | Email đăng nhập | Tên hiển thị | Vai trò (`roles`) | Pháp nhân (`legal_entity_ids`) | Chi nhánh phụ trách / làm việc (`branch_ids`) | Hồ sơ NV liên kết | MFA bắt buộc |
| :---: | :--- | :--- | :--- | :---: | :--- | :---: | :---: |
| `admin` | `admin@restaurant.example` | Administrator | `SYSTEM_ADMIN`, `HR_OFFICER`, `RESTAURANT_MANAGER`, `PAYROLL_OFFICER` | `1, 2` (Toàn cục) | `1, 2, 3, 4, 5` (Tất cả) | *(Không có)* | **Có** |
| `1` | `lukas.schneider@restaurant.example` | Lukas Schneider | `SYSTEM_ADMIN`, `HR_OFFICER`, `RESTAURANT_MANAGER` | `1` (`DEMO-BW`) | **`1` (`STU-01` · Demo Stuttgart Mitte, BW)** | `#1` (`E-0001`) | **Có** |
| `10` | `daniel.krueger@restaurant.example` | Daniel Krüger | `HR_OFFICER`, `PAYROLL_OFFICER` | `2` (`DEMO-NORTH`) | **`4` (`BER-01` · Demo Berlin Mitte, BE)** | `#10` (`E-0010`) | **Có** |
| `5` | `tobias.hoffmann@restaurant.example` | Tobias Hoffmann | **`RESTAURANT_MANAGER`** *(thuần)* | `1` | **`2` (`KAR-01` · Demo Karlsruhe City, BW)** | `#5` (`E-0005`) | Tùy chọn |
| `7` | `katharina.wagner@restaurant.example` | Katharina Wagner | **`RESTAURANT_MANAGER`** *(thuần)* | `1` | **`3` (`FRE-01` · Demo Freiburg Altstadt, BW)** | `#7` (`E-0007`) | Tùy chọn |
| `9` | `jonas.richter@restaurant.example` | Jonas Richter | **`RESTAURANT_MANAGER`** *(thuần)* | `2` | **`5` (`MUC-01` · Demo München Zentrum, BY)** | `#9` (`E-0009`) | Tùy chọn |
| `2` | `anna.mueller@restaurant.example` | Anna Müller | **`EMPLOYEE`** *(thuần)* | `1` | `1` (`STU-01`) | `#2` (`E-0002` · Server) | Tùy chọn |
| `3` | `markus.weber@restaurant.example` | Markus Weber | **`EMPLOYEE`** *(thuần)* | `1` | `1` (`STU-01`) | `#3` (`E-0003` · Chef) | Tùy chọn |
| `4` | `sophie.fischer@restaurant.example` | Sophie Fischer | **`EMPLOYEE`** *(thuần)* | `1` | `1` (`STU-01`) | `#4` (`E-0004` · **MuSchG**) | Tùy chọn |
| `6` | `felix.bauer@restaurant.example` | Felix Bauer | **`EMPLOYEE`** *(thuần)* | `1` | `2` (`KAR-01`) | `#6` (`E-0006` · **JArbSchG**) | Tùy chọn |
| `8` | `leonie.becker@restaurant.example` | Leonie Becker | **`EMPLOYEE`** *(thuần)* | `2` | `4` (`BER-01`) | `#8` (`E-0008` · Server) | Tùy chọn |
| `demo-hr` | `hr@atelier.local` | Lena Fischer (HR) | **`HR_OFFICER`** *(thuần)* | `1` (`DEMO-BW`) | `1, 2, 3` | *(Không có)* | **Có** |
| `demo-mgr` | `manager@atelier.local` | Jonas Weber (Manager) | **`RESTAURANT_MANAGER`** *(thuần)* | *(theo IAM)* | `1` (`STU-01`) | *(Không có)* | Tùy chọn |
| `demo-emp` | `employee@atelier.local` | Emma Schneider (Employee) | **`EMPLOYEE`** *(thuần)* | `1` | `1` (`STU-01`) | `#11` (`E-0011` · Server) | Tùy chọn |

### 2.2. Chuẩn bị 3 tài khoản bổ sung để kiểm thử đủ 8 vai trò
Để kiểm chứng đầy đủ các vai trò chưa có tài khoản thuần riêng trong seed (`FINANCE_APPROVER`, `AUDITOR`, `DPO`), thực hiện trước bước sau:
1. Đăng nhập bằng `admin@restaurant.example` (hoàn tất bước MFA TOTP).
2. Trên thanh bên trái → chọn **`Quản trị hệ thống`** → **`Tài khoản & Phân quyền`** (`#access`).
3. Bấm **`Tạo tài khoản`**, tạo lần lượt 3 tài khoản test gắn vào Pháp nhân `1` (`DEMO-BW`):
   - `finance.test@restaurant.example` — vai trò duy nhất: `FINANCE_APPROVER`, Pháp nhân: `1`, Chi nhánh: `1`.
   - `auditor.test@restaurant.example` — vai trò duy nhất: `AUDITOR`, Pháp nhân: `1`, Chi nhánh: `1`.
   - `dpo.test@restaurant.example` — vai trò duy nhất: `DPO`, Pháp nhân: `1`, Chi nhánh: `1`.
4. Copy liên kết kích hoạt / đặt mật khẩu 1 lần sinh ra để đặt mật khẩu và thiết lập TOTP cho 3 tài khoản này.

---

## 3. PHÂN QUYỀN CHI TIẾT: AI ĐƯỢC LÀM GÌ & KHÔNG ĐƯỢC LÀM GÌ

### 3.1. Ma trận 8 Vai trò RBAC × F00–F07

Ký hiệu trong bảng:
- **✅ Được phép**: Thao tác thành công (nhưng vẫn chịu ràng buộc phạm vi chi nhánh/pháp nhân ở mục 3.2).
- **👤 Chỉ cá nhân**: Chỉ xem/gửi cho dữ liệu gắn với `employee_id` của chính mình (`access.requireSelf`).
- **❌ Bị chặn (`403`)**: Backend trả `403 Forbidden`, đồng thời UI ẩn menu/nút tương ứng.

| Module | Thao tác / API cụ thể | `SYSTEM_ADMIN` | `HR_OFFICER` | `RESTAURANT_MANAGER` | `EMPLOYEE` | `PAYROLL_OFFICER` | `FINANCE_APPROVER` | `AUDITOR` | `DPO` |
| :---: | :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **F00** | Bắt buộc MFA TOTP khi vào nghiệp vụ | **Bắt buộc** | **Bắt buộc** | Tự chọn | Tự chọn | **Bắt buộc** | **Bắt buộc** | **Bắt buộc** | **Bắt buộc** |
| **F00** | Đổi ngôn ngữ DE/VI, Light/Dark, xem Bảo mật cá nhân & Thu hồi phiên của mình | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| **F00** | Xem, tạo, sửa User, reset mật khẩu (`#access`, `/iam/users/**`) | ✅ | ❌ | ❌ | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F00** | Xem Ma trận phân quyền SoD (`/iam/sod-matrix`) | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| **F00** | Xem Nhật ký hoạt động (`#activity`, `audit.read`) | ✅ Toàn bộ | ✅ Trong phạm vi | ❌ | ❌ | ❌ | ❌ | ✅ Trong phạm vi | ✅ Trong phạm vi |
| **F01** | Xem Pháp nhân, Chi nhánh, Địa điểm (`org.read`) | ✅ Toàn bộ | ✅ Phạm vi | ✅ Chi nhánh được giao | ❌ | ✅ Phạm vi | ✅ Phạm vi | ✅ Phạm vi | ✅ Phạm vi |
| **F01** | **Tạo mới Pháp nhân** (`POST /api/v1/org/entities`) | ✅ **Duy nhất** | ❌ | ❌ | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F01** | Sửa Pháp nhân; Tạo & sửa Chi nhánh, Địa điểm (`org.write`) | ✅ | ✅ Phạm vi | ❌ | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F01** | Bổ nhiệm Quản lý & Điều chuyển nhân viên (`assignment.write`) | ✅ | ✅ Phạm vi | ❌ | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F02** | Xem danh sách nhân viên cơ bản (`GET /workforce/employees`) | ✅ | ✅ Phạm vi | ✅ Chi nhánh quản lý | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F02** | **Xem chi tiết Hợp đồng, Lương, Hạn chế** (`GET /employees/{id}`) | ❌ *(SoD-02)* | ✅ Phạm vi | ❌ | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F02** | **Tạo NV, Hợp đồng, Mức lương, Hạn chế, Import CSV** (`workforce.write`) | ❌ *(SoD-02)* | ✅ Phạm vi | ❌ | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F03** | Xem Lịch ca (`GET /scheduling/shifts`) | ✅ Nháp+Công bố | ✅ Nháp+Công bố | ✅ Chi nhánh quản lý | 👤 Chỉ **PUBLISHED** | ❌ | ❌ | ❌ | ❌ |
| **F03** | Tạo Mẫu ca, Thêm/Xóa ca nháp, Kiểm tra ArbZG, Công bố (`schedule.write`) | ✅ | ✅ Phạm vi | ✅ Chi nhánh quản lý | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F03** | Gửi yêu cầu đổi ca (`POST /scheduling/swap-requests`) | 👤 *(nếu có NV)* | 👤 *(nếu có NV)* | 👤 | 👤 Ca của mình | ❌ | ❌ | ❌ | ❌ |
| **F03** | Duyệt / Từ chối đổi ca (`schedule.write`) | ✅ | ✅ Phạm vi | ✅ Chi nhánh quản lý | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F04** | Check-in / Check-out / Nghỉ giải lao / Xem công của mình | 👤 *(nếu có NV)* | 👤 *(nếu có NV)* | 👤 | 👤 | 👤 *(nếu có NV)* | 👤 *(nếu có NV)* | 👤 *(nếu có NV)* | 👤 *(nếu có NV)* |
| **F04** | Xem công chi nhánh & **Bổ sung giờ công thủ công** (`manual-entry`) | ✅ | ✅ Phạm vi | ✅ Chi nhánh quản lý | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F05** | Gửi đơn xin sửa giờ công (`POST /reconciliation/change-requests`) | 👤 *(nếu có NV)* | 👤 *(nếu có NV)* | 👤 | 👤 Công của mình | 👤 *(nếu có NV)* | 👤 *(nếu có NV)* | 👤 *(nếu có NV)* | 👤 *(nếu có NV)* |
| **F05** | Xem đối soát, Giải quyết ngoại lệ, Duyệt công, Khóa kỳ (`schedule.write`) | ✅ | ✅ Phạm vi | ✅ Chi nhánh quản lý | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F05** | Duyệt / Từ chối đơn sửa giờ **≤ 60 phút** (`PENDING`) | ✅ *(trừ đơn mình)* | ✅ *(trừ đơn mình)* | ✅ Chi nhánh *(trừ đơn mình)* | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F05** | Duyệt / Từ chối đơn sửa giờ **> 60 phút** (`HR_ESCALATED`) | ✅ *(trừ đơn mình)* | ✅ *(trừ đơn mình)* | ❌ **Bị chặn `403`** | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F06** | **Cấp / Duyệt số dư phép năm** (`POST /leaves/balances`) | ❌ | ✅ NV quản lý *(trừ mình)* | ❌ | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F06** | Nộp đơn xin nghỉ phép năm / không lương (`POST /leaves/requests`) | 👤 *(nếu có NV)* | 👤 *(nếu có NV)* | 👤 | 👤 | 👤 *(nếu có NV)* | 👤 *(nếu có NV)* | 👤 *(nếu có NV)* | 👤 *(nếu có NV)* |
| **F06** | Duyệt / Từ chối đơn nghỉ phép (`schedule.write`) | ✅ *(trừ đơn mình)* | ✅ *(trừ đơn mình)* | ✅ Chi nhánh *(trừ đơn mình)* | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F06** | **Ghi nhận hồ sơ nghỉ ốm eAU** (`POST /leaves/sickness`) | ❌ | ✅ Phạm vi | ❌ | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F06** | Xem hồ sơ nghỉ ốm (`GET /leaves/sickness`) | 👤 Chỉ của mình | ✅ Phạm vi | 👤 Chỉ của mình | 👤 Chỉ của mình | 👤 Chỉ của mình | 👤 Chỉ của mình | 👤 Chỉ của mình | 👤 Chỉ của mình |
| **F06** | Xác nhận ngày nghỉ bù §11 ArbZG (`compensatory-rests/{id}/fulfill`) | ✅ | ✅ Phạm vi | ✅ Chi nhánh quản lý | ❌ | ❌ | ❌ | ❌ | ❌ |
| **F07** | Xem Lịch ngày lễ theo bang (`GET /allowances/holidays`) | ✅ Chi nhánh | ✅ Chi nhánh | ✅ Chi nhánh | 👤 Chi nhánh trực | ✅ Chi nhánh | ✅ Chi nhánh | ✅ Chi nhánh | ✅ Chi nhánh |
| **F07** | Xem tổng hợp & chi tiết SFN (`allowance.read`) | ❌ *(SoD-02)* | ✅ Chi nhánh | ❌ | 👤 **Chỉ bảng công mình** | ✅ Chi nhánh | ❌ | ❌ | ❌ |
| **F07** | **Tính & Lưu phân đoạn SFN** (`POST /allowances/calculate/{id}`) | ❌ *(SoD-02)* | ✅ Chi nhánh | ❌ | ❌ | ✅ Chi nhánh | ❌ | ❌ | ❌ |

### 3.2. Cô lập Phạm vi & 5 Nguyên tắc Phân tách Nhiệm vụ (SoD)

1. **Phạm vi Dữ liệu Chi nhánh & Pháp nhân (`Access.java`):**
   - `RESTAURANT_MANAGER` chỉ thấy và thao tác trên **chi nhánh mình đang được phân công** (`manager_assignments` hoặc `user_accounts.branch_ids`):
     - Tobias (`tobias.hoffmann`) chỉ thấy `2 · KAR-01`, không xem/duyệt được `1 · STU-01`, `4 · BER-01` hay `5 · MUC-01`.
   - `HR_OFFICER` / `PAYROLL_OFFICER` chỉ quản lý nhân sự thuộc **pháp nhân/chi nhánh được cấp**:
     - Lukas (`legal_entity_ids = '1'`) không truy cập được nhân viên/chi nhánh thuộc Pháp nhân `2` (`DEMO-NORTH` — `BER-01`, `MUC-01`).
     - Daniel (`legal_entity_ids = '2'`) không truy cập được Pháp nhân `1` (`DEMO-BW`).
2. **SOD-01 — Cấm kết hợp `PAYROLL_OFFICER` + `FINANCE_APPROVER`:**
   - Gán đồng thời 2 vai trò này trên cùng một User bị từ chối với **`400 Bad Request`**.
3. **SOD-02 — Tách biệt Quản trị hệ thống (`SYSTEM_ADMIN`) & Dữ liệu Lương / Phụ cấp:**
   - `SYSTEM_ADMIN` thuần không có quyền `workforce.write`, `allowance.read`, `allowance.write`, và không thể mở chi tiết hợp đồng/tiền lương F02 hay tính SFN F07.
4. **SOD-03 — Nguyên tắc 4 mắt (Chặn tự phê duyệt cho chính mình):**
   - Không ai (kể cả Manager, HR hay Admin có gắn `employee_id`) được: tự duyệt bảng công của mình (`approveTimesheetDirect`), tự duyệt/từ chối đơn xin sửa giờ của mình (`approveChangeRequest` / `rejectChangeRequest`), tự duyệt/từ chối đơn nghỉ phép của mình (`reviewLeaveRequest`), hoặc tự cấp số dư phép cho bản thân (`approveLeaveBalance`). Hệ thống khóa nút trên UI và chặn **`403 Forbidden`** tại Backend.
5. **SOD-04 — Cấm điều chuyển trực tiếp xuyên Pháp nhân:**
   - Điều chuyển một nhân viên từ chi nhánh thuộc Pháp nhân `1` (`STU-01`) sang chi nhánh thuộc Pháp nhân `2` (`BER-01`) bị chặn **`400 Bad Request`**.
6. **SOD-05 — Duy nhất 1 Quản lý trưởng tại mỗi Chi nhánh trong cùng thời kỳ:**
   - Bổ nhiệm Quản lý thứ hai cho chi nhánh đã có Quản lý hiệu lực trùng khoảng `valid_from..valid_to` bị chặn **`400 Bad Request`**.
7. **Anti-Self-Lockout của Admin:**
   - Admin đang đăng nhập sửa chính mình thành ngừng hoạt động (`active = false`) hoặc tự bỏ role `SYSTEM_ADMIN` bị chặn **`400 Bad Request`**.

---

## 4. KỊCH BẢN KIỂM THỬ CHI TIẾT TỪNG BƯỚC (F00 → F07)

---

### F00 · Xác thực, MFA TOTP, Phiên làm việc, IAM & Kiểm toán

#### **TC-F00-01 · Đăng nhập nhân viên (không MFA), chuyển ngôn ngữ VI/DE, theme & quản lý phiên cá nhân**
- **Mục tiêu:** Kiểm tra đăng nhập thành công với vai trò không nhạy cảm (`EMPLOYEE`), không bị chặn tại `MfaGate`, chuyển đổi UI tức thì và tự thu hồi phiên cá nhân.
- **Tài khoản:** `anna.mueller@restaurant.example` (`EMPLOYEE`, `mfa_enabled = 0`).
- **Các bước thực hiện:**
  1. Mở `http://127.0.0.1:5173`. Nhập email `anna.mueller@restaurant.example` và mật khẩu → bấm **`Đăng nhập`**.
  2. Quan sát màn hình sau khi đăng nhập (kiểm tra các mục trên thanh bên trái).
  3. Bấm nút chuyển ngôn ngữ góc trên **`DE`** ↔ **`VI`** (có biểu tượng quả địa cầu, dùng được trên cả màn hình Đăng nhập, MFA Desktop/Mobile) và nút chuyển giao diện Sáng/Tối.
  4. Mở mục **`Quản trị hệ thống`** → **`Bảo mật tài khoản`** (`#security`).
  5. Đăng nhập thêm bằng tài khoản `anna.mueller` trên một cửa sổ ẩn danh khác, sau đó quay lại cửa sổ đầu tại `#security` bấm thu hồi phiên thứ hai.
- **Kết quả mong đợi:**
  - Bước 1–2: Vào thẳng giao diện chính **không qua màn hình MFA**. Thanh bên trái chỉ hiển thị các mục hợp lệ với `EMPLOYEE`: `Tổng quan`, `Lịch ca làm việc`, `Chấm công & Giờ nghỉ`, `Nghỉ phép & Nghỉ bù`, `Bảo mật tài khoản`; **ẩn hoàn toàn** `Hồ sơ & Hợp đồng`, `Đối soát & Duyệt giờ`, `Phụ cấp SFN & Ngày lễ`, `Chi nhánh`, `Pháp nhân`, `Tài khoản & Phân quyền`, `Nhật ký hoạt động`.
  - Bước 3: Toàn bộ nhãn, cột bảng, ngày tháng chuyển chuẩn giữa tiếng Việt và tiếng Đức.
  - Bước 5: Phiên ở cửa sổ ẩn danh mất hiệu lực ở thao tác kế tiếp (trả `401 Unauthorized`).
- **Kiểm chứng MySQL Workbench:**
  ```sql
  SELECT id, actor_id, action, target, detail, created_at
  FROM audit_events
  WHERE actor_id = '2'
  ORDER BY created_at DESC LIMIT 10;
  ```

#### **TC-F00-02 · Bắt buộc MFA TOTP cho 6 vai trò nhạy cảm & Chống dùng lại mã OTP (Replay Attack)**
- **Mục tiêu:** Xác nhận 6 vai trò nhạy cảm (`SYSTEM_ADMIN`, `HR_OFFICER`, `PAYROLL_OFFICER`, `FINANCE_APPROVER`, `AUDITOR`, `DPO`) bắt buộc hoàn tất TOTP trước khi truy cập nghiệp vụ; mỗi mã 6 số chỉ dùng được 1 lần trong cửa sổ 30 giây.
- **Tài khoản:** `lukas.schneider@restaurant.example` hoặc `hr@atelier.local` (`Atelier!2026Demo`).
- **Các bước thực hiện:**
  1. Mở cửa sổ ẩn danh hoặc xóa cookie, đăng nhập bằng `hr@atelier.local` (`HR_OFFICER` thuần).
  2. Khi màn hình dừng ở **`Thiết lập bảo vệ 2 yếu tố (TOTP)`** hoặc **`Xác thực 2 yếu tố (TOTP)`** (`MfaGate`), **chưa nhập mã**, mở DevTools Console của chính tab đó và thử gửi request lấy dữ liệu nghiệp vụ:
     ```javascript
     fetch("/api/v1/workforce/employees", { credentials: "include" }).then(r => r.json().then(d => console.log(r.status, d)))
     ```
  3. Quét mã / nhập khóa bí mật TOTP vào ứng dụng Authenticator, lấy mã 6 số hợp lệ và gửi **`Xác nhận mã`** (`POST /api/v1/auth/mfa/verify`).
  4. Ngay trong cùng khung 30 giây đó (hoặc dùng API `/api/v1/auth/mfa/verify`), thử gửi lại **chính mã OTP 6 số vừa dùng thành công**.
- **Kết quả mong đợi:**
  - Bước 2: API trả **`403 Forbidden`** với thông điệp *"Bitte zuerst die Zwei-Faktor-Anmeldung abschließen."* (`mfa_verified` của session còn `false`).
  - Bước 3: Xác thực thành công (`200`), vào được giao diện chính và gọi được `/api/v1/workforce/employees`.
  - Bước 4: Dùng lại cùng mã TOTP trong cùng bước thời gian bị **từ chối** (ngăn replay attack).
- **Kiểm chứng MySQL Workbench:**
  ```sql
  SELECT id, email, mfa_enabled, last_totp_step FROM user_accounts WHERE email IN ('hr@atelier.local', 'lukas.schneider@restaurant.example');
  SELECT id, user_id, agent, revoked, expires_at, created_at FROM account_sessions ORDER BY created_at DESC LIMIT 5;
  ```

#### **TC-F00-03 · Khóa đăng nhập Brute-force (5 lần sai → 900s) không gia hạn khóa khi đang bị khóa**
- **Mục tiêu:** Kiểm tra cơ chế khóa tài khoản sau 5 lần nhập sai liên tiếp (`900` giây = `15` phút) và đảm bảo các lần thử thêm trong lúc đang bị khóa không làm tăng `failures` lên `6` hay đẩy lùi mốc `locked_until`.
- **Tài khoản kiểm thử:** `anna.mueller@restaurant.example` (chỉ thử trên môi trường test, hoặc dùng tài khoản test mới tạo để không ảnh hưởng tài khoản khác).
- **Các bước thực hiện:**
  1. Kiểm tra DB trước khi test: `failures = 0, locked_until IS NULL`.
  2. Tại màn hình đăng nhập, nhập sai mật khẩu liên tiếp **5 lần**.
  3. Kiểm tra cột `failures` và `locked_until` trong MySQL Workbench.
  4. Ngay sau lần thứ 5 (trong vòng 15 phút), thử đăng nhập sai lần thứ **6**, và thử đăng nhập **đúng mật khẩu** ở lần thứ **7**.
  5. *(Tùy chọn mở khóa ngay trong DB để test tiếp các case sau)*: Sau khi kiểm chứng xong, có thể reset thủ công hoặc đợi hết 15 phút để đăng nhập lại bằng mật khẩu đúng.
- **Kết quả mong đợi:**
  - Lần 1–4: trả `401`, `failures` tăng `1 → 4`, `locked_until` vẫn `NULL`.
  - Lần 5: trả `401`, `failures = 5`, `locked_until` được gán = thời điểm hiện tại `+ 900` giây.
  - Lần 6 (sai) và Lần 7 (đúng) trong lúc đang khóa: **đều trả `401`** thông báo tài khoản đang bị khóa, **`failures` giữ nguyên `= 5`** và **`locked_until` giữ nguyên không bị đẩy lùi**.
  - Sau khi hết hạn khóa (hoặc mở khóa), đăng nhập đúng mật khẩu → **`failures` reset về `0`** và `locked_until = NULL`.
- **Kiểm chứng MySQL Workbench:**
  ```sql
  SELECT id, email, failures, locked_until FROM user_accounts WHERE email = 'anna.mueller@restaurant.example';
  ```

#### **TC-F00-04 · Quản trị IAM (`#access`): Chặn SOD-01, chống tự khóa Admin, vô hiệu hóa user thu hồi phiên**
- **Mục tiêu:** Kiểm chứng toàn quyền IAM chỉ dành cho `SYSTEM_ADMIN`, kiểm tra **SOD-01**, bảo vệ không tự khóa Admin, và vô hiệu hóa tài khoản thu hồi phiên tức thì.
- **Tài khoản:** `admin@restaurant.example` (`SYSTEM_ADMIN` đã qua MFA).
- **Các bước thực hiện:**
  1. Vào **`Tài khoản & Phân quyền`** (`#access`) → bấm **`Tạo tài khoản`**.
  2. Điền thông tin tạo mới user test `sod01.test@restaurant.example`, tích đồng thời 2 vai trò **`Kế toán tiền lương` (`PAYROLL_OFFICER`)** và **`Duyệt chi tài chính` (`FINANCE_APPROVER`)** → bấm Lưu.
  3. Bỏ tích `FINANCE_APPROVER` → đổi thành vai trò đơn lẻ **`Kiểm toán` (`AUDITOR`)** → gắn Pháp nhân `1` (`DEMO-BW`), Chi nhánh `1` (`STU-01`) → bấm Lưu.
  4. Mở sửa chính tài khoản **`Administrator`** (`admin@restaurant.example`): thử (a) tắt trạng thái hoạt động, hoặc (b) bỏ tích vai trò `Quản trị hệ thống` (`SYSTEM_ADMIN`) → bấm **`Lưu thay đổi`**.
  5. Tạo hoặc chọn một tài khoản test phụ đang đăng nhập ở cửa sổ ẩn danh khác, bấm chỉnh sửa tài khoản đó → bỏ tích hoạt động (`active = false`) → Lưu; sau đó thử thao tác ở cửa sổ ẩn danh.
- **Kết quả mong đợi:**
  - Bước 2: Bị chặn **`400 Bad Request` (SOD-01)** — không cho phép kết hợp `PAYROLL_OFFICER` + `FINANCE_APPROVER`.
  - Bước 3: Lưu thành công tài khoản `AUDITOR`.
  - Bước 4: Cả (a) và (b) đều bị chặn **`400 Bad Request`** (Admin không thể tự vô hiệu hóa hay tự tước quyền `SYSTEM_ADMIN` của chính mình).
  - Bước 5: Các phiên của user bị vô hiệu hóa lập tức không còn hợp lệ (`401` ở request tiếp theo).
- **Kiểm chứng MySQL Workbench:**
  ```sql
  SELECT id, email, roles, legal_entity_ids, branch_ids, active FROM user_accounts WHERE email LIKE '%.test@%' OR id = 'admin';
  SELECT action, target, detail, created_at FROM audit_events WHERE action IN ('ACCOUNT_CREATED', 'ACCOUNT_UPDATED') ORDER BY created_at DESC LIMIT 5;
  ```

#### **TC-F00-05 · Chặn truy cập IAM/Audit trái phép & Phạm vi Nhật ký hoạt động của `AUDITOR` / `DPO`**
- **Mục tiêu:** Đảm bảo `RESTAURANT_MANAGER` và `HR_OFFICER` không truy cập được IAM; còn `AUDITOR` và `DPO` xem được Nhật ký hoạt động (`#activity`) đúng phạm vi pháp nhân (gồm cả log không gắn `branch_id` như `ACCOUNT_CREATED`, `WORKFORCE_IMPORTED`).
- **Tài khoản:** `tobias.hoffmann@restaurant.example` (`RESTAURANT_MANAGER`), `hr@atelier.local` (`HR_OFFICER`), và `auditor.test@restaurant.example` (`AUDITOR` · Pháp nhân `1`).
- **Các bước thực hiện:**
  1. Đăng nhập `tobias.hoffmann`, kiểm tra thanh bên trái và thử điều hướng trực tiếp tới `#access` hoặc `#activity`, đồng thời thử gọi `GET /api/v1/iam/users` qua Console.
  2. Đăng nhập `hr@atelier.local` (qua MFA), thử gọi `POST /api/v1/iam/users` hoặc `GET /api/v1/iam/users`.
  3. Đăng nhập `auditor.test@restaurant.example` (qua MFA, thuộc Pháp nhân `1`), mở mục **`Nhật ký hoạt động`** (`#activity`).
- **Kết quả mong đợi:**
  - Bước 1: Menu ẩn `Tài khoản & Phân quyền` và `Nhật ký hoạt động`; vào URL trực tiếp hiện thông báo *"Khu vực này được bảo vệ"*; API `/api/v1/iam/users` trả **`403 Forbidden`**.
  - Bước 2: `HR_OFFICER` thuần bị chặn **`403 Forbidden`** tại mọi endpoint `/iam/users`.
  - Bước 3: `AUDITOR` thấy cả sự kiện gắn chi nhánh thuộc Pháp nhân `1` (ví dụ `STU-01`, `KAR-01`) **lẫn sự kiện cấp pháp nhân không gắn `branch_id`** (như `ACCOUNT_CREATED`, `WORKFORCE_IMPORTED`), và **không thấy** sự kiện thuộc Pháp nhân `2` (`BER-01`, `MUC-01`).

---

### F01 · Pháp nhân, Chi nhánh, Địa điểm làm việc & Điều chuyển

#### **TC-F01-01 · `SYSTEM_ADMIN` tạo Pháp nhân mới, Chi nhánh mới (tự sinh Địa điểm mặc định)**
- **Mục tiêu:** Kiểm tra quy trình khởi tạo cơ cấu tổ chức F01 đầy đủ.
- **Tài khoản:** `admin@restaurant.example` (`SYSTEM_ADMIN`).
- **Các bước thực hiện:**
  1. Vào **`Nhân sự & tổ chức`** → **`Pháp nhân`** (`#entities`) → bấm **`Thêm pháp nhân`**.
  2. Nhập Mã: `AT-SOUTH-01`, Tên: `Süd Gastronomie GmbH`, Số ĐKKD: `HRB 998877`, Địa chỉ: `Maximilianstraße 12, München` → bấm Lưu.
  3. Vào mục **`Chi nhánh`** (`#branches`) → bấm **`Thêm chi nhánh`**.
  4. Chọn Pháp nhân: `Süd Gastronomie GmbH`, Mã chi nhánh: `MUC-TEST`, Tên: `Atelier Test München`, Thành phố: `München`, Vùng bang: `BY (Bayern)`, Múi giờ: `Europe/Berlin` → bấm Lưu.
  5. Bấm vào chi nhánh vừa tạo → chọn **`Thêm địa điểm`** để tạo thêm khu vực làm việc phụ (ví dụ `Biergarten / Sân vườn`).
- **Kết quả mong đợi:**
  - Pháp nhân, chi nhánh mới và tối thiểu 1 `WorkLocation` mặc định (`Hauptstandort`) + 1 địa điểm vừa thêm được lưu thành công với `id` dạng UUID.
- **Kiểm chứng MySQL Workbench:**
  ```sql
  SELECT id, code, name, active FROM legal_entities ORDER BY id DESC LIMIT 3;
  SELECT id, code, name, legal_entity_id, state_code, city, timezone, active FROM branches ORDER BY id DESC LIMIT 3;
  SELECT id, branch_id, name, active FROM work_locations ORDER BY id DESC LIMIT 5;
  ```

#### **TC-F01-02 · Phân tách quyền tạo Pháp nhân vs sửa Pháp nhân/Chi nhánh & Cô lập Chi nhánh**
- **Mục tiêu:** Chứng minh chỉ duy nhất `SYSTEM_ADMIN` được tạo Pháp nhân mới (`POST /org/entities`); `HR_OFFICER` chỉ sửa trong pháp nhân được giao; `RESTAURANT_MANAGER` chỉ đọc chi nhánh mình phụ trách.
- **Tài khoản:** `hr@atelier.local` (`HR_OFFICER` thuần) và `tobias.hoffmann@restaurant.example` (`RESTAURANT_MANAGER` · `KAR-01`).
- **Các bước thực hiện:**
  1. Đăng nhập `hr@atelier.local`, mở mục **`Pháp nhân`** (`#entities`) và kiểm tra nút **`Thêm pháp nhân`**; sau đó thử gửi trực tiếp request:
     ```javascript
     fetch("/api/v1/org/entities", { method: "POST", headers: {"Content-Type":"application/json"}, body: JSON.stringify({code:"FORBID", name:"Test"}), credentials: "include" }).then(r => console.log(r.status))
     ```
  2. Đăng nhập `tobias.hoffmann`, mở mục **`Chi nhánh`** (`#branches`) và thử tìm `STU-01` hoặc `BER-01`, kiểm tra sự tồn tại của các nút Thêm/Sửa chi nhánh, Địa điểm.
- **Kết quả mong đợi:**
  - Bước 1: `HR_OFFICER` **không có** nút `Thêm pháp nhân` và gọi `POST /api/v1/org/entities` trả **`403 Forbidden`**.
  - Bước 2: `tobias.hoffmann` chỉ thấy duy nhất **`Demo Karlsruhe City (KAR-01)`**, không có nút thêm/sửa chi nhánh (`org.write`), cố gọi `PUT /api/v1/org/branches/1` trả **`403 Forbidden`**.

#### **TC-F01-03 · Chặn SOD-05 (Trùng Quản lý chi nhánh), SOD-04 (Điều chuyển xuyên Pháp nhân) & Điều chuyển hợp lệ**
- **Mục tiêu:** Kiểm tra ràng buộc toàn vẹn lịch sử phân công nhân sự và quản lý chi nhánh.
- **Tài khoản:** `lukas.schneider@restaurant.example` (`HR_OFFICER`, Pháp nhân `1`).
- **Các bước thực hiện:**
  1. Vào **`Nhân sự & tổ chức`** → **`Nhân sự & Phân công`** (`#people`).
  2. Bấm **`Phân công quản lý`**: chọn `Demo Stuttgart Mitte (STU-01)` (đang có `Lukas Schneider` làm quản lý từ `2026-01-01`), chọn một quản lý khác (ví dụ `Tobias Hoffmann`), nhập `Hiệu lực từ ngày = 2026-06-01` → bấm Lưu.
  3. Bấm **`Phân công nhân viên`**: chọn `Anna Müller` (đang làm tại `STU-01` · Pháp nhân `1`), chọn chi nhánh đích `Demo Berlin Mitte (BER-01)` thuộc **Pháp nhân `2`** → bấm Lưu.
  4. Thực hiện điều chuyển hợp lệ trong **cùng Pháp nhân `1`**: chọn phân công `HOME` hiện tại của `Markus Weber` tại `STU-01` (hoặc tạo một phân công `TEMPORARY` / kết thúc phân công cũ trước khi chuyển sang `FRE-01` — cùng Pháp nhân `1`).
- **Kết quả mong đợi:**
  - Bước 2: Bị chặn **`400 Bad Request` (SOD-05)** vì mỗi chi nhánh chỉ có tối đa 1 Quản lý trưởng hiệu lực trong cùng khoảng thời gian.
  - Bước 3: Bị chặn **`400 Bad Request` (SOD-04)** vì không cho phép điều chuyển xuyên Pháp nhân `DEMO-BW` → `DEMO-NORTH`.
  - Bước 4: Thành công. Bảng `employee_assignments` ghi nhận `address_snapshot` và `state_code` tại thời điểm phân công.
- **Kiểm chứng MySQL Workbench:**
  ```sql
  SELECT id, manager_id, branch_id, valid_from, valid_to FROM manager_assignments ORDER BY id;
  SELECT id, employee_id, branch_id, kind, valid_from, valid_to, state_code, address_snapshot, reason FROM employee_assignments ORDER BY employee_id, valid_from;
  ```

---

### F02 · Hồ sơ Nhân sự, Hợp đồng, Lương MiLoG 2026, Hạn chế & CSV Import

#### **TC-F02-01 · Chặn quyền `RESTAURANT_MANAGER` & `SYSTEM_ADMIN` thuần đối với dữ liệu lương/hợp đồng**
- **Mục tiêu:** Xác nhận quản lý nhà hàng chỉ thấy thông tin cơ bản nhân viên thuộc chi nhánh mình quản lý (không thấy chi tiết hợp đồng/lương), không được tạo/sửa/import NV; `SYSTEM_ADMIN` thuần bị chặn theo **SOD-02**.
- **Tài khoản:** `tobias.hoffmann@restaurant.example` (`RESTAURANT_MANAGER` · `KAR-01`) và tài khoản `SYSTEM_ADMIN` thuần (nếu test tách riêng).
- **Các bước thực hiện:**
  1. Đăng nhập `tobias.hoffmann`, mở mục **`Hồ sơ & Hợp đồng`** (`#workforce`).
  2. Quan sát danh sách nhân viên hiển thị và nút hành động phía trên bảng.
  3. Thử bấm vào dòng của `Felix Bauer` (`KAR-01`) hoặc gọi trực tiếp qua Console:
     ```javascript
     fetch("/api/v1/workforce/employees/6", { credentials: "include" }).then(r => console.log("detail:", r.status));
     fetch("/api/v1/workforce/employees/2", { credentials: "include" }).then(r => console.log("other_branch:", r.status));
     ```
- **Kết quả mong đợi:**
  - Bước 1–2: Chỉ thấy nhân viên chi nhánh `2 · KAR-01` (`Tobias Hoffmann`, `Felix Bauer`); các cột hợp đồng / mức lương để trống (`—`), **ẩn hoàn toàn** 2 nút `Thêm nhân viên` và `Nhập tệp CSV`.
  - Bước 3: Cả `GET /employees/6` lẫn `/employees/2` (khác chi nhánh) đều trả **`403 Forbidden`** (với `tobias.hoffmann` không có quyền `workforce.write` / xem chi tiết hợp đồng).

#### **TC-F02-02 · Kiểm tra Luật MiLoG 2026 (`≥ 13,90 €/h`) & Trần Minijob 2026 (`≤ 603,00 €/tháng`)**
- **Mục tiêu:** Xác minh kiểm tra mức lương tối thiểu theo ngày hiệu lực `2026-01-01` (`13,90 €/h`) và trần thu nhập tháng Minijob 2026 (`603,00 €`).
- **Tài khoản:** `lukas.schneider@restaurant.example` (`HR_OFFICER` · Pháp nhân `1`, chi nhánh `1 · STU-01`).
- **Các bước thực hiện:**
  1. Vào **`Hồ sơ & Hợp đồng`** (`#workforce`) → bấm **`Thêm nhân viên`**.
  2. Nhập thông tin nhân viên mới ở `Demo Stuttgart Mitte (STU-01)`:
     - Mã nhân sự: `E-2026-01`, Tên: `Hanna`, Họ: `Bauer`, Email: `hanna.bauer@restaurant.example`
     - Chi nhánh: `STU-01`, Vị trí: `Phục vụ (Service)`
     - Loại hợp đồng: `Không thời hạn (UNLIMITED)`, Hình thức lương: `Theo giờ (HOURLY)`
     - Ngày tuyển dụng: `2026-05-01`, Giờ làm việc tuần: `20`
     - **Mức lương giờ (€/h):** nhập **`13.89`** → bấm **`Tạo hồ sơ nhân viên`**.
  3. Sửa **`Mức lương giờ (€/h)`** thành **`13.90`** → bấm **`Tạo hồ sơ nhân viên`**.
  4. Kiểm tra **`MINIJOB` 2026 (`≤ 603,00 €/tháng`)**: bấm **`Thêm nhân viên`** (hoặc gửi `POST /api/v1/workforce/employees/{id}/contracts`) chọn Loại hợp đồng **`Minijob (MINIJOB)`**, Hình thức lương **`Theo tháng (MONTHLY)`**, ngày hiệu lực `2026-06-01`, nhập lương tháng **`604.00`** → Lưu; sau đó đổi thành **`603.00`** → Lưu. Mở chi tiết hồ sơ nhân viên vừa tạo, kiểm tra 2 tab **`Lịch sử hợp đồng`** và **`Lịch sử lương`**.
- **Kết quả mong đợi:**
  - Bước 2 (`13.89 €/h`): Bị chặn **`400 Bad Request`** với thông báo vi phạm MiLoG 2026 (`>= 13,90 €/h`).
  - Bước 3 (`13.90 €/h`): Lưu thành công. Sinh bản ghi trong `employees`, `employee_refs`, `employee_assignments`, `employment_contracts` (`ACTIVE`) và `wage_rates` (`APPROVED`).
  - Bước 4: `MINIJOB` `604,00 €/tháng` bị chặn **`400 Bad Request`** (vượt trần `603,00 €` năm 2026); `603,00 €/tháng` lưu thành công và hiển thị đúng trên tab `Lịch sử hợp đồng` / `Lịch sử lương`.
- **Kiểm chứng MySQL Workbench:**
  ```sql
  SELECT e.employee_id, e.employee_code, e.display_name, e.hire_date,
         c.contract_id, c.contract_type, c.pay_type, c.standard_weekly_minutes, c.status,
         w.wage_rate_id, w.gross_hourly_eur, w.gross_monthly_eur, w.approval_status, w.valid_from
  FROM employees e
  JOIN employment_contracts c ON e.employee_id = c.employee_id
  JOIN wage_rates w ON c.contract_id = w.contract_id
  WHERE e.employee_code = 'E-2026-01';
  ```

#### **TC-F02-03 · Điều kiện bảo vệ (`WorkRestriction`) & Hiển thị nhân viên có `hire_date` tương lai**
- **Mục tiêu:** Kiểm tra validate `WorkRestriction` và xác nhận nhân viên vừa tuyển có ngày nhận việc trong tương lai vẫn hiển thị để HR & Quản lý chi nhánh xếp ca trước.
- **Tài khoản:** `lukas.schneider@restaurant.example` (`STU-01`).
- **Các bước thực hiện:**
  1. Tạo nhân viên mới ở `STU-01` qua **`Thêm nhân viên`** với **`Ngày tuyển dụng / Bắt đầu = ngày đầu tháng sau`** (tương lai), lương `14.50 €/h`.
  2. Ghi nhận thêm `WorkRestriction` cho nhân viên đó qua `POST /api/v1/workforce/employees/{employeeId}/restrictions` từ Console với dữ liệu sai trước: `maxDailyMinutes = 0` hoặc `validTo < validFrom`.
  3. Gửi lại request hợp lệ: `restrictionType = "MATERNITY_PROTECTION"`, `validFrom = hôm nay`, `maxDailyMinutes = 510`, `allowNightShift = false`, `allowSunday = false`, `schedulingRuleSummary = "MuSchG 20-06"`.
  4. Mở lại hồ sơ nhân viên trong UI `#workforce` → tab **`Điều kiện bảo vệ (JArbSchG/MuSchG)`** để kiểm tra hiển thị.
  5. Chuyển sang **`Lịch ca làm việc`** (`#scheduling`), chọn chi nhánh `STU-01` → mở danh sách nhân viên trong modal **`Thêm ca trực`**.
- **Kết quả mong đợi:**
  - Bước 2: Bị chặn **`400 Bad Request`**.
  - Bước 3–4: Lưu thành công vào `work_restrictions` và hiển thị tóm tắt quy tắc trên tab `Điều kiện bảo vệ` (bảo vệ riêng tư GDPR/BDSG).
  - Bước 5: Nhân viên có ngày nhận việc tương lai vẫn hiển thị trong danh sách để xếp ca trước từ ngày hiệu lực.
- **Kiểm chứng MySQL Workbench:**
  ```sql
  SELECT restriction_id, employee_id, restriction_type, valid_from, valid_to, max_daily_minutes, allow_night_shift, allow_sunday
  FROM work_restrictions ORDER BY restriction_id DESC LIMIT 5;
  ```

#### **TC-F02-04 · Nhập CSV (`Dry-Run` & Nhập chính thức) chuẩn định dạng Đức (`;`, dấu phẩy thập phân, nhiều lỗi đồng thời)**
- **Mục tiêu:** Kiểm tra parser CSV chịu lỗi tốt (dấu `;`, ngoặc kép chứa dấu phẩy `"Müller, Max"`, số thập phân dấu phẩy `37,5`), chế độ **Dry-Run không ghi DB**, báo đủ mọi lỗi trên cùng 1 dòng (không dừng sớm), và kiểm tra ngày quá khứ chưa cấu hình MiLoG (`2020-01-01`).
- **Tài khoản:** `lukas.schneider@restaurant.example` (`HR_OFFICER` · Pháp nhân `1`, Chi nhánh `1`).
- **Các bước thực hiện:**
  1. Mở **`Hồ sơ & Hợp đồng`** (`#workforce`) → bấm **`Nhập tệp CSV`**.
  2. Dán nội dung CSV chuẩn `;` (khớp đúng 13 cột theo chuẩn modal UI: `employee_code,first_name,last_name,email,date_of_birth,hire_date,branch_id,position_id,contract_type,pay_type,weekly_hours,hourly_wage,monthly_wage`) vào ô **`Nội dung CSV`**:
     ```csv
     employee_code;first_name;last_name;email;date_of_birth;hire_date;branch_id;position_id;contract_type;pay_type;weekly_hours;hourly_wage;monthly_wage
     IMP-001;Max;"Müller, Max";imp001@restaurant.example;1995-04-12;2026-05-01;1;1;UNLIMITED;HOURLY;37,5;14,50;
     IMP-002;Old;MiLoG;imp002@restaurant.example;1994-01-10;2020-01-01;1;1;UNLIMITED;HOURLY;20;13,90;
     IMP-003;Multi;Error;imp003@restaurant.example;1996-08-20;2026-05-01;4;1;UNLIMITED;HOURLY;0;13,90;
     ```
  3. Bấm **`Kiểm tra dữ liệu`** *(Dry-Run)*. Quan sát bảng lỗi trả về và kiểm tra MySQL (`employees`).
  4. Xóa 2 dòng lỗi (`IMP-002`, `IMP-003`), chỉ giữ lại dòng hợp lệ `IMP-001` → bấm **`Xác nhận nhập dữ liệu`**.
- **Kết quả mong đợi:**
  - Bước 3 (Dry-Run):
    - **Không ghi bất kỳ bản ghi nào** vào bảng `employees` hoặc `import_jobs`.
    - Dòng `IMP-001`: **Hợp lệ** (`37,5` giờ/tuần được quy đổi thành `2250` phút; tên có dấu ngoặc kép `"Müller, Max"` đọc nguyên vẹn).
    - Dòng `IMP-002`: Báo lỗi ở cột `hire_date` (chưa có bảng MiLoG cho năm `2020-01-01`).
    - Dòng `IMP-003`: Báo đồng thời cả 2 lỗi trên cùng 1 dòng — vừa báo `branch_id` ngoài phạm vi (`4 · BER-01` thuộc Pháp nhân `2`) vừa báo `weekly_hours` (`0`) không hợp lệ.
  - Bước 4 (Import chính thức): Tạo thành công `IMP-001` vào `employees` và ghi nhận `import_jobs.created_by_user_id = '1'`.
- **Kiểm chứng MySQL Workbench:**
  ```sql
  SELECT e.employee_id, e.employee_code, e.display_name, c.standard_weekly_minutes, w.gross_hourly_eur
  FROM employees e
  JOIN employment_contracts c ON e.employee_id = c.employee_id
  JOIN wage_rates w ON c.contract_id = w.contract_id
  WHERE e.employee_code = 'IMP-001';

  SELECT job_id, created_by_user_id, total_rows, success_rows, error_rows, status, created_at_utc
  FROM import_jobs ORDER BY job_id DESC LIMIT 3;
  ```

---

### F03 · Mẫu ca, Xếp lịch tuần, Luật lao động Đức & Đổi ca

#### **TC-F03-01 · Cô lập lịch ca của `EMPLOYEE`: Chỉ thấy ca `PUBLISHED` của chính mình**
- **Mục tiêu:** Đảm bảo nhân viên không thấy ca ở trạng thái `DRAFT`, không thấy lịch ca của đồng nghiệp, và bị chặn mọi API thay đổi lịch.
- **Tài khoản:** `lukas.schneider@restaurant.example` (tạo nháp ở `STU-01`) → `anna.mueller@restaurant.example` (`EMPLOYEE` · `STU-01`).
- **Các bước thực hiện:**
  1. Đăng nhập `lukas.schneider`, vào **`Lịch ca làm việc`** (`#scheduling`), tạo 1 ca `DRAFT` cho `Anna Müller` và 1 ca `PUBLISHED` cho `Markus Weber` trong tuần hiện tại (`STU-01`).
  2. Đăng xuất → đăng nhập bằng **`anna.mueller@restaurant.example`** → mở **`Lịch ca làm việc`** (`#scheduling`).
  3. Quan sát danh sách ca hiển thị, nút thao tác trên thanh công cụ, và thử gọi qua Console:
     ```javascript
     fetch("/api/v1/scheduling/shifts", { method: "POST", headers: {"Content-Type":"application/json"}, body: "{}", credentials: "include" }).then(r => console.log(r.status))
     ```
- **Kết quả mong đợi:**
  - Bước 2: Anna **tuyệt đối không thấy** ca `DRAFT` của chính mình vừa được tạo ở Bước 1 và không thấy ca của `Markus Weber` hay `Sophie Fischer`; chỉ thấy các ca `PUBLISHED` của chính Anna.
  - Bước 3: Ẩn nút `Thêm ca trực`, `Công bố lịch làm việc`, `Xóa ca nháp`. Gọi API tạo/xóa/công bố trả **`403 Forbidden`**.

#### **TC-F03-02 · Kiểm tra vi phạm Luật lao động Đức (MuSchG, JArbSchG, ArbZG §3/§4/§5)**
- **Mục tiêu:** Kiểm chứng cả 3 tầng luật Đức khi thêm ca & kiểm tra trước khi công bố (`POST /scheduling/check`).
- **Tài khoản:** `lukas.schneider@restaurant.example` (`STU-01`) và `tobias.hoffmann@restaurant.example` (`KAR-01`).
- **Các bước thực hiện:**
  1. **(MuSchG — `lukas.schneider` tại `STU-01`):** Chọn **`Thêm ca trực`** cho **Sophie Fischer (`#4` · `MATERNITY_PROTECTION`)**:
     - (1a) Giờ `14:00` → `20:30` cùng ngày.
     - (1b) Một ca vào ngày **Chủ nhật** (`09:00` → `15:00`).
     - (1c) Một ca kéo dài `9h` thực tế (ví dụ `08:00` → `17:30`, nghỉ `30m` = `540m > 510m`).
  2. **(JArbSchG — `tobias.hoffmann` tại `KAR-01`):** Chọn **`Thêm ca trực`** cho **Felix Bauer (`#6` · `YOUTH_PROTECTION`)**:
     - (2a) Ca sáng sớm `05:30` → `13:30` (bắt đầu trước `06:00`).
     - (2b) Ca tối `14:00` → `22:15` (kết thúc sau `22:00`).
     - (2c) Ca ngày dài `9h` thực tế (`08:00` → `17:45`, nghỉ `45m` = `540m > 480m`).
  3. **(ArbZG §5 Nghỉ 11h nối sát nhau — `lukas.schneider` tại `STU-01`):** Tạo cho **Anna Müller (`#2`)** ca thứ nhất `08:00` → `12:00`, rồi bấm **`Thêm ca trực`** tạo ngay ca thứ hai nối sát đuôi cùng ngày `12:00` → `16:00` (`0 phút` nghỉ giữa ca).
  4. **(ArbZG §3 & §4 — `lukas.schneider` tại `STU-01`):** Tạo cho **Markus Weber (`#3`)** các ca trên những ngày khác nhau rồi bấm **`Công bố lịch làm việc`** để xem kết quả `check`:
     - (4a) Ca đúng `6h00` (`08:00` → `14:00`, nghỉ `0m`).
     - (4b) Ca `6h05` (`08:00` → `14:05`, nghỉ `0m`).
     - (4c) Ca `10h30` thực tế (`08:00` → `19:15`, nghỉ `45m` = `630m > 600m`).
- **Kết quả mong đợi:**
  - (1a), (1b), (1c): Hiện lỗi `BLOCKER` — `MUSCHG_NIGHT_WORK_BAN` (kể cả kết thúc trong khoảng `20:01–20:59`), `RESTRICTION_SUNDAY_BAN`, và `MAX_DAILY_EXCEEDED` (`> 8.5h` / `510m`).
  - (2a), (2b), (2c): Hiện lỗi `BLOCKER` — `JARBSCHG_NIGHT_WORK` (chỉ cho phép `06:00–22:00`, `< 16` tuổi `06:00–20:00`), `MAX_DAILY_EXCEEDED` (`> 8h` / `480m`).
  - (3): Ca `12:00–16:00` bị chặn ngay với **`400 Bad Request` (`REST_PERIOD_VIOLATION`)** do khoảng nghỉ `0.0h < 11.0h` (ArbZG §5).
  - (4a): **Không** sinh cảnh báo nghỉ giải lao thừa ở mốc đúng `6h00` (`360m`).
  - (4b): Sinh cảnh báo **`WARNING`** thiếu nghỉ `30m` theo ArbZG §4 (`> 360m`).
  - (4c): Chặn **`BLOCKER`** vượt quá `10h/ngày` theo ArbZG §3 (`> 600m`).
- **Kiểm chứng MySQL Workbench:**
  ```sql
  SELECT shift_id, employee_id, branch_id, planned_start_utc, planned_end_utc, planned_break_minutes, status
  FROM shift_schedules ORDER BY shift_id DESC LIMIT 10;
  ```

#### **TC-F03-03 · Công bố lịch tuần (`notifications`), Xóa ca nháp & Chặn xóa ca đã công bố (`409`)**
- **Mục tiêu:** Kiểm tra thao tác xóa ca `DRAFT`, bảo vệ ca `PUBLISHED` và sinh thông báo cho nhân viên khi công bố.
- **Tài khoản:** `lukas.schneider@restaurant.example` (`STU-01`).
- **Các bước thực hiện:**
  1. Tạo 2 ca hợp lệ (`DRAFT`) cho `Anna Müller` và `Markus Weber` tại `STU-01` (ví dụ `09:00–15:00`, nghỉ `30m`, vào 2 ngày khác nhau).
  2. Trên 1 ca `DRAFT`, bấm **`Xóa ca nháp`** → kiểm tra thông tin trên modal **`Xác nhận xóa ca làm việc`** → bấm **`Xác nhận xóa ca`**.
  3. Bấm **`Công bố lịch làm việc`** → khi kết quả `check` không có `BLOCKER`, bấm xác nhận công bố.
  4. Thử gọi API xóa ca vừa chuyển sang `PUBLISHED`: `DELETE /api/v1/scheduling/shifts/{id}`.
- **Kết quả mong đợi:**
  - Bước 2: Modal xác nhận hiển thị đúng tên nhân viên, ngày, khung giờ, phút nghỉ; xóa thành công `DRAFT` khỏi `shift_schedules`.
  - Bước 3: Ca còn lại chuyển sang `status = 'PUBLISHED'`, `published_at_utc` được điền và bảng `notifications` sinh thông báo lịch ca mới cho nhân viên tương ứng.
  - Bước 4: Bị chặn **`409 Conflict`** — không cho xóa ca đã `PUBLISHED`.
- **Kiểm chứng MySQL Workbench:**
  ```sql
  SELECT shift_id, employee_id, status, published_at_utc, version_number FROM shift_schedules ORDER BY shift_id DESC LIMIT 5;
  SELECT notification_id, recipient_user_id, title, message, notification_type, status, created_at_utc FROM notifications ORDER BY notification_id DESC LIMIT 5;
  ```

#### **TC-F03-04 · Đổi ca (`Đổi ca & Sàn ca trống`): Chặn trùng đơn `PENDING` & Hiển thị đúng tên đồng nghiệp**
- **Mục tiêu:** Kiểm tra luồng nhân viên gửi đổi ca cho đồng nghiệp cùng chi nhánh, chống gửi trùng đơn, chặn quản lý chi nhánh khác duyệt, và cập nhật `employee_id` của ca sau khi duyệt.
- **Tài khoản:** `anna.mueller` (`#2` · `STU-01`), `tobias.hoffmann` (`KAR-01`), `lukas.schneider` (`STU-01`).
- **Các bước thực hiện:**
  1. Đăng nhập `anna.mueller`, vào **`Lịch ca làm việc`** (`#scheduling`) → bấm **`Đổi ca & Sàn ca trống`**.
  2. Chọn một ca `PUBLISHED` sắp tới của Anna, chọn đồng nghiệp nhận ca là **`Markus Weber`** (`#3`, cùng chi nhánh `STU-01`), nhập lý do → bấm **`Gửi yêu cầu đổi ca`**.
  3. Quan sát danh sách đơn đổi ca vừa gửi trong modal (cột người nhận ca).
  4. Thử chọn lại **cùng ca đó** của Anna và gửi thêm 1 yêu cầu đổi ca nữa trong khi đơn cũ đang `PENDING`.
  5. Đăng nhập `tobias.hoffmann` (quản lý `KAR-01`) → thử gọi API duyệt đơn đổi ca của Anna ở `STU-01`: `POST /api/v1/scheduling/swap-requests/{id}/approve`.
  6. Đăng nhập `lukas.schneider` (`STU-01`) → vào `Đổi ca & Sàn ca trống` → bấm **`Phê duyệt đổi ca`** cho đơn của Anna.
- **Kết quả mong đợi:**
  - Bước 3: Tên đồng nghiệp nhận ca hiển thị đúng **`Markus Weber`** (không bị hiển thị mã `#3`).
  - Bước 4: Bị chặn **`409 Conflict`** (mỗi ca chỉ được có 1 đơn đổi ca đang chờ).
  - Bước 5: Tobias bị chặn **`403 Forbidden`** vì không quản lý chi nhánh `STU-01`.
  - Bước 6: Đơn chuyển `APPROVED`, `reviewed_by_user_id = '1'`, và **`shift_schedules.employee_id` của ca tương ứng đổi từ `2` sang `3`**.
- **Kiểm chứng MySQL Workbench:**
  ```sql
  SELECT swap_request_id, source_shift_id, requested_by_employee_id, target_employee_id, status, reviewed_by_user_id
  FROM shift_swap_requests ORDER BY swap_request_id DESC LIMIT 3;
  SELECT shift_id, employee_id, branch_id, status FROM shift_schedules WHERE shift_id = (SELECT source_shift_id FROM shift_swap_requests ORDER BY swap_request_id DESC LIMIT 1);
  ```

---

### F04 · Chấm công trực tiếp, Nghỉ giải lao & Bổ sung giờ công thủ công

#### **TC-F04-01 · Check-in, Nghỉ giải lao dưới 60 giây (không làm tròn lên 1 phút) & Check-out**
- **Mục tiêu:** Kiểm tra đồng hồ `Europe/Berlin`, luồng check-in/break/resume/check-out và đảm bảo nghỉ `< 60 giây` ghi đúng `0` phút (không gây lỗi lệch với `break_records` khi tính F07).
- **Tài khoản:** `anna.mueller@restaurant.example` (`EMPLOYEE` · `#2`).
- **Các bước thực hiện:**
  1. Đăng nhập `anna.mueller`, vào **`Chấm công & Giờ nghỉ`** (`#attendance`).
  2. Kiểm tra đồng hồ hiển thị đúng múi giờ `Europe/Berlin` (không lệch theo giờ trình duyệt Việt Nam).
  3. Bấm **`Vào ca (Check-in)`** → trạng thái chuyển thành **`Đang làm việc trong ca`**.
  4. Bấm **`Nghỉ giải lao (Break)`** → trạng thái chuyển **`Đang trong giờ nghỉ giải lao`**.
  5. Chờ **15–30 giây (`< 60 giây`)** rồi bấm **`Tiếp tục làm việc (Resume)`**.
  6. Bấm **`Tan ca (Check-out)`**.
- **Kết quả mong đợi:**
  - `attendance_events` ghi nhận `CHECK_IN`, `CHECK_OUT`.
  - `break_records.duration_minutes = 0` và `attendance_timesheets.actual_break_minutes = 0` (khớp nhau hoàn toàn, không làm tròn lên `1`).
- **Kiểm chứng MySQL Workbench:**
  ```sql
  SELECT event_id, employee_id, event_type, event_time_utc, source FROM attendance_events WHERE employee_id = 2 ORDER BY event_id DESC LIMIT 4;
  SELECT break_id, employee_id, break_type, start_time_utc, end_time_utc, duration_minutes FROM break_records WHERE employee_id = 2 ORDER BY break_id DESC LIMIT 3;
  SELECT timesheet_id, employee_id, work_date, actual_start_utc, actual_end_utc, actual_break_minutes, worked_minutes, status FROM attendance_timesheets WHERE employee_id = 2 ORDER BY timesheet_id DESC LIMIT 3;
  ```

#### **TC-F04-02 · Chấm công ca qua nửa đêm (`00:00` Berlin)**
- **Mục tiêu:** Đảm bảo sau `00:00` hôm sau, trạng thái đang trực của ca bắt đầu trước nửa đêm vẫn còn nguyên và có thể Check-out chính xác.
- **Tài khoản:** `markus.weber@restaurant.example` (`EMPLOYEE` · `#3`).
- **Các bước thực hiện:**
  1. Thiết lập dữ liệu trong MySQL Workbench cho một ca đang mở của Markus bắt đầu lúc `22:00` giờ Berlin ngày hôm qua (chưa có `actual_end_utc`), hoặc đợi qua mốc `00:00` Berlin sau khi check-in:
     ```sql
     -- Ví dụ tạo bản ghi đang mở bắt đầu 22:00 Berlin hôm qua (UTC = 21:00 mùa đông / 20:00 mùa hè)
     INSERT INTO attendance_timesheets (employee_id, branch_id, work_date, actual_start_utc, actual_break_minutes, worked_minutes, late_minutes, early_departure_minutes, overtime_minutes, status, has_exception, is_locked, recalculation_required)
     VALUES (3, 1, DATE_SUB(CURDATE(), INTERVAL 1 DAY), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 1 DAY), '21:00:00'), 0, 0, 0, 0, 0, 'OPEN', 0, 0, 0);
     ```
  2. Đăng nhập `markus.weber` (vào ngày hôm nay sau `00:00` Berlin), mở **`Chấm công & Giờ nghỉ`** (`#attendance`).
  3. Kiểm tra thẻ trạng thái và bấm **`Tan ca (Check-out)`**.
- **Kết quả mong đợi:**
  - `GET /api/v1/attendance/status` vẫn hiển thị **`Đang làm việc trong ca`** (không hiện `Chưa vào ca làm việc`).
  - Bấm **`Tan ca (Check-out)`** cập nhật thành công `actual_end_utc`, `worked_minutes` và đổi `status = 'PENDING_APPROVAL'` trên đúng timesheet qua đêm đó.
- **Kiểm chứng MySQL Workbench:**
  ```sql
  SELECT timesheet_id, employee_id, work_date, actual_start_utc, actual_end_utc, worked_minutes, status
  FROM attendance_timesheets WHERE employee_id = 3 ORDER BY timesheet_id DESC LIMIT 3;
  ```

#### **TC-F04-03 · Bổ sung giờ công thủ công (`manual-entry`): Chặn Employee, Chặn kỳ đã khóa & Tự sinh ngoại lệ ArbZG §4**
- **Mục tiêu:** Kiểm tra phân quyền `manual-entry`, bảo vệ kỳ công đã khóa và kiểm tra tự động sinh ngoại lệ thiếu nghỉ giải lao ArbZG §4.
- **Tài khoản:** `anna.mueller` (`EMPLOYEE`), `tobias.hoffmann` (`KAR-01`), `lukas.schneider` (`STU-01`).
- **Các bước thực hiện:**
  1. Đăng nhập `anna.mueller`, kiểm tra nút `Bổ sung giờ công thủ công` không hiển thị; gọi `POST /api/v1/attendance/manual-entry` qua Console.
  2. Đăng nhập `tobias.hoffmann` (`KAR-01`), mở **`Bổ sung giờ công thủ công`**, kiểm tra danh sách nhân viên chọn được và thử gửi API `employeeId = 2` (`Anna Müller` tại `STU-01`).
  3. Đăng nhập `lukas.schneider` (`STU-01`), mở **`Bổ sung giờ công thủ công`**:
     - (3a) Nếu `STU-01` có kỳ đã khóa đến ngày `K`: chọn ngày `<= K` cho `Markus Weber` (`#3`) → bấm Lưu.
     - (3b) Chọn một ngày **chưa khóa** của `Markus Weber`, nhập `08:00` → `15:00` (`7 giờ = 420 phút`), `Phút nghỉ = 0`, nhập lý do → bấm Lưu.
- **Kết quả mong đợi:**
  - Bước 1: Anna bị chặn **`403 Forbidden`**.
  - Bước 2: Tobias chỉ chọn được nhân viên `KAR-01`; cố gửi cho nhân viên `STU-01` bị chặn **`403 Forbidden`**.
  - Bước 3a: Ngày thuộc kỳ đã khóa bị chặn **`409 Conflict`**.
  - Bước 3b: Tạo thành công `status = 'PENDING_APPROVAL'` với **`has_exception = 1`**, đồng thời sinh bản ghi **`INSUFFICIENT_BREAK`** trong `attendance_exceptions` vì ca `> 6h` nhưng nghỉ `< 30` phút (ArbZG §4).
- **Kiểm chứng MySQL Workbench:**
  ```sql
  SELECT t.timesheet_id, t.employee_id, t.work_date, t.worked_minutes, t.actual_break_minutes, t.has_exception, t.status,
         e.exception_id, e.exception_type, e.severity, e.status AS exception_status
  FROM attendance_timesheets t
  LEFT JOIN attendance_exceptions e ON t.timesheet_id = e.timesheet_id
  WHERE t.employee_id = 3 ORDER BY t.timesheet_id DESC LIMIT 3;
  ```

---

### F05 · Đối soát giờ công, Đơn điều chỉnh leo thang & Khóa kỳ

#### **TC-F05-01 · Cô lập Chi nhánh & Chặn nhân viên ở màn hình Đối soát (`#reconciliation`)**
- **Mục tiêu:** Đảm bảo `RESTAURANT_MANAGER` chỉ thấy KPI, bảng đối soát và đơn sửa giờ của chi nhánh mình quản lý; `EMPLOYEE` bị chặn hoàn toàn.
- **Tài khoản:** `anna.mueller` (`EMPLOYEE`) và `tobias.hoffmann` (`RESTAURANT_MANAGER` · `KAR-01`).
- **Các bước thực hiện:**
  1. Đăng nhập `anna.mueller`, kiểm tra thanh bên trái và thử gọi `/api/v1/reconciliation/kpis` qua Console.
  2. Đăng nhập `tobias.hoffmann` (`KAR-01`), mở **`Giờ công & phụ cấp`** → **`Đối soát & Duyệt giờ`** (`#reconciliation`).
  3. Quan sát bảng `Bảng đối soát ca` và tab `Đơn xin sửa giờ`, đồng thời thử truyền `branchId=1` qua Console:
     ```javascript
     fetch("/api/v1/reconciliation/kpis?branchId=1", { credentials: "include" }).then(r => console.log(r.status));
     fetch("/api/v1/reconciliation/change-requests?branchId=1", { credentials: "include" }).then(r => console.log(r.status));
     ```
- **Kết quả mong đợi:**
  - Bước 1: `anna.mueller` không có menu `Đối soát & Duyệt giờ`; API trả **`403 Forbidden`**.
  - Bước 2–3: Tobias chỉ thấy dữ liệu của `2 · KAR-01` (Felix Bauer, Tobias Hoffmann); mọi request sang `branchId=1` (`STU-01`) trả **`403 Forbidden`**.

#### **TC-F05-02 · SOD-03: Chặn tự phê duyệt bảng công & đơn sửa giờ của chính bản thân**
- **Mục tiêu:** Chứng minh quản lý / HR không thể tự duyệt công hoặc tự duyệt/từ chối đơn điều chỉnh giờ công của chính mình.
- **Tài khoản:** `tobias.hoffmann@restaurant.example` (`#5` · `KAR-01`).
- **Các bước thực hiện:**
  1. Đăng nhập `tobias.hoffmann`, vào **`Chấm công & Giờ nghỉ`** (`#attendance`) → tự thực hiện **Check-in** rồi **Check-out** (hoặc gửi đơn **`Xin sửa giờ`** trên dòng bảng công của chính Tobias).
  2. Chuyển sang **`Đối soát & Duyệt giờ`** (`#reconciliation`).
  3. Tìm dòng bảng công của **Tobias Hoffmann** ở tab **`Bảng đối soát ca`** và dòng đơn sửa giờ của **Tobias Hoffmann** ở tab **`Đơn xin sửa giờ`**.
  4. Thử gọi trực tiếp API duyệt cho chính timesheet/request đó của Tobias via Console (`POST /api/v1/reconciliation/timesheets/{id}/approve`).
- **Kết quả mong đợi:**
  - Bước 3: Nút **`Duyệt`** và nút **`Xem xét & Duyệt`** trên các dòng của Tobias bị **vô hiệu hóa (disabled)**, khi di chuột vào hiện tooltip **`"Vi phạm SoD: Không thể tự duyệt ca của chính mình"`** / **`"Vi phạm SoD: Không thể tự xét duyệt yêu cầu của chính mình"`**.
  - Bước 4: API trả **`403 Forbidden` (SOD-03)**. Phải dùng tài khoản khác có thẩm quyền quản lý chi nhánh `KAR-01` (như `admin@restaurant.example` hoặc HR Pháp nhân `1` nếu được gắn chi nhánh `2`) mới duyệt được.

#### **TC-F05-03 · Quy trình Đơn xin sửa giờ (`≤ 60m` vs `> 60m HR_ESCALATED`) & Đồng bộ `break_records`**
- **Mục tiêu:** Kiểm tra hiển thị giờ gốc theo `Europe/Berlin`, tính `deltaMinutes`, phân cấp thẩm quyền `≤ 60m` (Manager) vs `> 60m` (`HR_ESCALATED` — Manager bị chặn ở cả Duyệt và Từ chối), đồng bộ `break_records` khi sửa phút nghỉ và chặn từ chối lại đơn đã `APPROVED`.
- **Tài khoản:** `felix.bauer` (`#6` · `KAR-01`), `tobias.hoffmann` (`RESTAURANT_MANAGER` · `KAR-01`), `admin@restaurant.example` (`HR_OFFICER` toàn cục — do `KAR-01` cần tài khoản có `HR_OFFICER` được phân quyền chi nhánh `2` hoặc `admin`).
- **Các bước thực hiện:**
  1. Dùng `tobias.hoffmann` ở `#attendance` → `Bổ sung giờ công thủ công` cho **Felix Bauer (`#6`)** 2 ngày chưa khóa (ví dụ `08:00` → `16:00`, nghỉ `0` phút).
  2. Đăng nhập `felix.bauer`, mở **`Chấm công & Giờ nghỉ`** (`#attendance`), kiểm tra 2 dòng vừa tạo → bấm **`Xin sửa giờ`** trên từng dòng:
     - **Đơn A (lệch ≤ 60 phút):** Đổi giờ ra từ `16:00` thành `16:30` (`delta = 30m`), nhập lý do → **`Gửi yêu cầu điều chỉnh`**.
     - **Đơn B (lệch > 60 phút & đổi nghỉ):** Đổi giờ ra từ `16:00` thành `17:30` (`delta = 90m > 60m`) **VÀ** đổi **`Phút nghỉ đề xuất`** từ `0` thành **`30`** phút → nhập lý do → **`Gửi yêu cầu điều chỉnh`**.
     *(Kiểm tra thêm với ca đêm `22:00 → 04:00`: kiểm chứng preview thời lượng làm việc & `deltaMinutes` không bị tính âm).*
  3. Đăng nhập **`tobias.hoffmann`** (`RESTAURANT_MANAGER`), vào `#reconciliation` → tab **`Đơn xin sửa giờ`**:
     - (3a) Duyệt **Đơn A (`≤ 60m`)** bằng nút `Xem xét & Duyệt` → `Phê duyệt`.
     - (3b) Trên **Đơn B (nhãn `Lệch > 60p (Cần HR duyệt)` / `HR_ESCALATED`)**: thử gọi API/thao tác **Phê duyệt** và **Từ chối** (`reject`).
  4. Đăng nhập **`admin@restaurant.example`** (vai trò `HR_OFFICER` qua MFA), vào `#reconciliation` → **`Đơn xin sửa giờ`** → mở **Đơn B** → bấm **`Phê duyệt`**.
  5. Sau khi Đơn B đã `APPROVED`, thử gửi tiếp `POST /api/v1/reconciliation/change-requests/{idB}/reject`.
- **Kết quả mong đợi:**
  - Bước 2: Đơn A lưu với `status = 'PENDING', requires_hr_escalation = 0`. Đơn B lưu với `status = 'HR_ESCALATED', requires_hr_escalation = 1`.
  - Bước 3a: Tobias duyệt **Đơn A** thành công.
  - Bước 3b: Tobias bị chặn **`403 Forbidden`** ở **cả hai** hành động Duyệt và Từ chối đối với đơn `> 60m`.
  - Bước 4: HR duyệt **Đơn B** thành công:
    - `attendance_adjustments` ghi đúng `adjusted_by_user_id = 'admin'`, `old_break_minutes = 0`, `new_break_minutes = 30`.
    - `attendance_timesheets` cập nhật `actual_end_utc`, `actual_break_minutes = 30`, `worked_minutes`, `early_departure_minutes`.
    - `break_records` được đồng bộ thành **1 bản ghi nghỉ dài `30` phút** nằm hợp lệ trong khung giờ làm mới (để F07 phân đoạn chính xác).
  - Bước 5: Từ chối lại đơn đã `APPROVED` bị chặn **`400 Bad Request`**.
- **Kiểm chứng MySQL Workbench:**
  ```sql
  SELECT request_id, timesheet_id, employee_id, delta_minutes, requires_hr_escalation, status, decided_by_user_id
  FROM attendance_change_requests WHERE employee_id = 6 ORDER BY request_id DESC LIMIT 5;

  SELECT adjustment_id, timesheet_id, change_request_id, adjusted_by_user_id, old_break_minutes, new_break_minutes, reason
  FROM attendance_adjustments ORDER BY adjustment_id DESC LIMIT 3;

  SELECT break_id, employee_id, start_time_utc, end_time_utc, duration_minutes
  FROM break_records WHERE employee_id = 6 ORDER BY break_id DESC LIMIT 3;
  ```

#### **TC-F05-04 · Xử lý Ngoại lệ trước khi duyệt & Khóa kỳ chấm công (`Period Lock`)**
- **Mục tiêu:** Đảm bảo không thể duyệt trực tiếp bảng công đang có ngoại lệ `OPEN`, không thể khóa kỳ khi còn công chưa duyệt hoặc đơn sửa giờ đang chờ, và sau khi khóa mọi thay đổi vào kỳ đã khóa đều bị chặn.
- **Tài khoản:** `lukas.schneider@restaurant.example` (`STU-01`).
- **Các bước thực hiện:**
  1. Ở `#reconciliation` (`STU-01`), chọn dòng bảng công của `Markus Weber` có ngoại lệ `INSUFFICIENT_BREAK` (tạo từ TC-F04-03): thử bấm nút **`Duyệt`** trực tiếp (nút này sẽ tự khóa khi còn ngoại lệ `OPEN`).
  2. Bấm **`Xử lý (1)`** (hoặc **`Chi tiết`**) trên dòng đó → xem `Danh sách cảnh báo luật lao động` → nhập ghi chú và bấm **`Xác nhận giải quyết`** → sau đó đóng modal và bấm **`Duyệt`**.
  3. Chọn tab **`Khóa kỳ chấm công`**, chọn ngày khóa bao trùm một ngày vẫn còn bảng công `PENDING_APPROVAL` hoặc còn đơn sửa giờ `PENDING` → bấm **`Xác nhận khóa kỳ công`** → **`Khóa kỳ công`**.
  4. Duyệt hết tất cả bảng công và xử lý hết các đơn sửa giờ cho tới ngày khóa `T`, rồi thực hiện lại thao tác **`Khóa kỳ công`**.
  5. Sau khi đã khóa tới `T`, thử: (a) gửi đơn xin sửa giờ mới trên một timesheet thuộc `<= T`; (b) dùng `Bổ sung giờ công thủ công` cho ngày `<= T`.
- **Kết quả mong đợi:**
  - Bước 1: Chặn không cho duyệt trực tiếp khi còn ngoại lệ `OPEN` (`409`).
  - Bước 2: Sau khi giải quyết ngoại lệ, duyệt bảng công thành công (`status = 'APPROVED'`, `approved_by_user_id = '1'`).
  - Bước 3: Bị chặn **`409 Conflict`** vì còn bảng công `PENDING_APPROVAL` hoặc đơn điều chỉnh đang chờ.
  - Bước 4: Khóa thành công → mọi `attendance_timesheets` thuộc `STU-01` có `work_date <= T` chuyển `is_locked = 1`.
  - Bước 5: Cả (a) và (b) đều bị chặn — gửi đơn sửa giờ trên timesheet đã khóa trả **`400 Bad Request`**, còn `manual-entry` vào ngày đã khóa trả **`409 Conflict`**.
- **Kiểm chứng MySQL Workbench:**
  ```sql
  SELECT timesheet_id, employee_id, work_date, status, has_exception, approved_by_user_id, is_locked
  FROM attendance_timesheets WHERE branch_id = 1 ORDER BY work_date DESC LIMIT 10;
  ```

---

### F06 · Nghỉ phép năm BUrlG, Nghỉ ốm eAU (EntgFG) & Nghỉ bù ArbZG §11

#### **TC-F06-01 · Phân quyền Cấp phép năm BUrlG §7(3), Hạn chuyển tiếp `31/03` & Chặn tự duyệt đơn**
- **Mục tiêu:** Chứng minh `RESTAURANT_MANAGER` không được cấp số dư phép năm; HR không tự cấp số dư cho chính mình; phép chuyển tiếp hết hiệu lực sau `31/03`; nhân viên không tự duyệt đơn nghỉ phép của mình.
- **Tài khoản:** `tobias.hoffmann` (`RESTAURANT_MANAGER`), `lukas.schneider` (`HR_OFFICER` · `STU-01`), `anna.mueller` (`EMPLOYEE` · `#2`).
- **Các bước thực hiện:**
  1. Đăng nhập `tobias.hoffmann`, mở **`Nghỉ phép & Nghỉ bù`** (`#leave`) → kiểm tra có form cấp số dư phép hay nút **`Ghi nhận nghỉ ốm eAU`** không; thử gọi `POST /api/v1/leaves/balances` qua Console.
  2. Đăng nhập `lukas.schneider` (`STU-01`), ở tab **`Số dư phép năm (BUrlG)`**:
     - (2a) Bấm **`Cấp / Duyệt phép năm`**, chọn chính **`Lukas Schneider` (`#1`)** → bấm **`Duyệt số dư`**.
     - (2b) Chọn **`Anna Müller` (`#2`)** (hoặc bấm **`Cập nhật`** trên dòng của Anna), Năm `2026`, `Ngày được cấp = 20`, `Ngày chuyển sang = 5` → bấm **`Duyệt số dư`**.
  3. Đăng nhập **`anna.mueller`**, vào **`Nghỉ phép & Nghỉ bù`** (`#leave`):
     - Mở modal **`Nộp đơn xin nghỉ`**, kiểm tra các loại nghỉ hiển thị.
     - Chọn **`ANNUAL`**, xin nghỉ **22 ngày làm việc** trong **tháng 06/2026** (sau hạn `2026-03-31`) → bấm Gửi.
     - Đổi lại xin nghỉ **2 ngày làm việc** trong **tháng 06/2026** → bấm Gửi.
     - Kiểm tra trên bảng **`Đơn xin nghỉ & Phê duyệt`** xem Anna có nút Duyệt/Từ chối không.
  4. Đăng nhập **`lukas.schneider`** (`STU-01`) → mở tab **`Đơn xin nghỉ & Phê duyệt`** → bấm phê duyệt đơn `2 ngày` của Anna.
- **Kết quả mong đợi:**
  - Bước 1: Tobias không có UI cấp phép năm hay ghi nghỉ ốm; gọi API trả **`403 Forbidden`**.
  - Bước 2a: Tự cấp số dư phép cho chính mình bị chặn **`403 Forbidden` (SOD-03)**.
  - Bước 2b: Lưu thành công `leave_balances` cho Anna (`entitled_days = 20, carried_days = 5, remaining_days = 25, expiry_date = '2026-03-31'`).
  - Bước 3:
    - Form chỉ hiện các loại có thật trong `leave_types` cho nhân viên tự gửi (`ANNUAL`, `UNPAID`), không cho tự gửi `SICK` / `CHILD_SICK` / `COMP_REST` qua đơn phép.
    - Đơn `22 ngày` trong tháng 06/2026 bị chặn **`409 Conflict`** vì `5` ngày chuyển tiếp đã hết hạn vào `2026-03-31` theo BUrlG §7(3) (sau `31/03` chỉ còn tối đa `20` ngày).
    - Đơn `2 ngày` lưu thành công (`PENDING`); Anna không thấy nút Duyệt/Từ chối trên đơn của mình.
  - Bước 4: Lukas duyệt thành công (`status = 'APPROVED'`, `reviewed_by_user_id = '1'`), **`leave_balances.used_days`** của Anna tăng `+2` và **`remaining_days`** giảm `-2`.
- **Kiểm chứng MySQL Workbench:**
  ```sql
  SELECT b.balance_id, b.employee_id, lt.leave_code, b.leave_year, b.entitled_days, b.carried_days, b.used_days, b.remaining_days, b.expiry_date, b.approval_status
  FROM leave_balances b JOIN leave_types lt ON b.leave_type_id = lt.leave_type_id
  WHERE b.employee_id = 2;

  SELECT leave_request_id, employee_id, leave_type_id, start_date, end_date, requested_days, status, reviewed_by_user_id
  FROM leave_requests WHERE employee_id = 2 ORDER BY leave_request_id DESC LIMIT 5;
  ```

#### **TC-F06-02 · Nghỉ ốm eAU (EntgFG §3 & Bảo vệ dữ liệu y tế DSGVO)**
- **Mục tiêu:** Kiểm tra quy định trả `100%` lương tiếp tục theo EntgFG §3 (`>= 4 tuần` thâm niên vs `CHILD_SICK` = `0%`), bảo mật DSGVO (chỉ lưu mã chứng từ eAU, ẩn thông tin bệnh, không lộ sang nhân viên khác hoặc quản lý không có `workforce.write`), và chặn trùng ngày phép/ốm.
- **Tài khoản:** `lukas.schneider` (`HR_OFFICER`), `tobias.hoffmann` (`RESTAURANT_MANAGER`), `anna.mueller` (`EMPLOYEE`), `markus.weber` (`EMPLOYEE` · `#3`).
- **Các bước thực hiện:**
  1. Đăng nhập `lukas.schneider`, vào **`Nghỉ phép & Nghỉ bù`** (`#leave`) → bấm **`Ghi nhận nghỉ ốm eAU`**:
     - Chọn **Markus Weber (`#3`)** (thâm niên `>= 4` tuần), khoảng `2026-11-24` đến `2026-11-26`, nghỉ ốm bản thân (`SICK`, không tích nghỉ chăm con ốm), nhập mã chứng từ eAU (không có ô nhập mã bệnh ICD) → Lưu.
     - Ghi tiếp một hồ sơ nghỉ ốm khác cho Markus vào ngày **`2026-11-25`** (trùng ngày).
     - Ghi thêm 1 hồ sơ nghỉ chăm con ốm (**`CHILD_SICK`**) cho Anna (`#2`) vào ngày trống khác (ví dụ `2026-12-01..2026-12-02`) → Lưu.
  2. Đăng nhập `markus.weber` → nộp đơn xin nghỉ phép năm (`ANNUAL`) vào đúng ngày **`2026-11-25`** (trùng hồ sơ nghỉ ốm).
  3. Kiểm tra tab **`Nghỉ ốm (EntgFG / DSGVO)`** dưới lần lượt các tài khoản: `anna.mueller`, `tobias.hoffmann`, `lukas.schneider`.
- **Kết quả mong đợi:**
  - Bước 1: Hồ sơ `SICK` của Markus có `is_continued_pay_eligible = 1`, `gross_pay_impact_percent = 100.00`. Hồ sơ `CHILD_SICK` của Anna có `is_continued_pay_eligible = 0`, `gross_pay_impact_percent = 0.00`. Ghi trùng ngày `2026-11-25` bị chặn **`409 Conflict`**.
  - Bước 2: Nộp đơn nghỉ phép đè lên ngày nghỉ ốm bị chặn **`409 Conflict`**.
  - Bước 3 (DSGVO): `anna.mueller` chỉ thấy hồ sơ của riêng Anna; `tobias.hoffmann` (không có `workforce.write`) chỉ thấy của riêng Tobias (không xem được nghỉ ốm của Felix); chỉ `HR_OFFICER` trong phạm vi mới xem được danh sách nghỉ ốm nhân viên mình quản lý, và không lưu bất kỳ mã bệnh ICD nào.
- **Kiểm chứng MySQL Workbench:**
  ```sql
  SELECT absence_id, employee_id, leave_type_id, start_date, end_date, has_medical_certificate,
         is_continued_pay_eligible, gross_pay_impact_percent, verification_status, confidential_document_ref, recorded_by_user_id
  FROM absence_records ORDER BY absence_id DESC LIMIT 5;
  ```

#### **TC-F06-03 · Nghỉ bù ArbZG §11(3) (Hạn `14 ngày` Chủ nhật / `56 ngày` Ngày lễ & Chặn ngày bất hợp lệ)**
- **Mục tiêu:** Kiểm tra tự động sinh bản ghi nghỉ bù khi duyệt công Chủ nhật/Ngày lễ và kiểm tra đầy đủ ràng buộc hợp lệ của ngày nghỉ bù `restDate`.
- **Tài khoản:** `lukas.schneider@restaurant.example` (`STU-01`) hoặc `tobias.hoffmann@restaurant.example` (`KAR-01`).
- **Các bước thực hiện:**
  1. Bổ sung & duyệt (`APPROVED`) 1 bảng công làm việc vào ngày **Chủ nhật** cho `Markus Weber` (`#3` · `STU-01`) (và/hoặc 1 ngày **Lễ** theo bang `BW`, ví dụ `2026-11-01`).
  2. Mở **`Nghỉ phép & Nghỉ bù`** (`#leave`) → chọn tab **`Hạn nghỉ bù (§ 11 ArbZG)`**.
  3. Trên dòng nghỉ bù vừa sinh (`status = PENDING`, `deadline_date = +14 ngày` cho Chủ nhật hoặc `+56 ngày` cho Ngày lễ), thử xác nhận **`restDate`** lần lượt với 4 trường hợp:
     - (3a) Ngày `<= related_work_date` (trước hoặc bằng ngày làm việc).
     - (3b) Ngày `> deadline_date` (quá hạn 14 ngày / 56 ngày).
     - (3c) Ngày nằm trong hạn nhưng trùng **ngày có ca đã `PUBLISHED`** / **ngày nghỉ phép** / **ngày lễ theo bang**.
     - (3d) Một **ngày trống hợp lệ** nằm sau `related_work_date` và `<= deadline_date`.
- **Kết quả mong đợi:**
  - Bước 2: Bản ghi `compensatory_rest_days` hiển thị đúng `deadline_date` (`+14d` Chủ nhật, `+56d` Lễ).
  - Bước 3a, 3b, 3c: Đều bị chặn **`409 Conflict`** với thông báo rõ ràng.
  - Bước 3d: Cập nhật thành công → `status = 'COMPLETED'`, `rest_date` được lưu lại.
- **Kiểm chứng MySQL Workbench:**
  ```sql
  SELECT rest_id, employee_id, branch_id, related_work_date, rest_date, deadline_date, rest_kind, status
  FROM compensatory_rest_days ORDER BY rest_id DESC LIMIT 5;
  ```

---

### F07 · Ngày lễ theo bang & Phụ cấp SFN (§3b EStG / §1 SvEV)

#### **TC-F07-01 · Phân quyền F07 (`allowance.*`) & Lịch ngày lễ chính xác theo từng bang (BW vs Berlin)**
- **Mục tiêu:** Chứng minh `RESTAURANT_MANAGER`, `EMPLOYEE`, `FINANCE_APPROVER`, `SYSTEM_ADMIN` thuần và `AUDITOR` **không được** xem báo cáo tổng hợp chi nhánh hay kích hoạt tính/lưu phụ cấp SFN; kiểm chứng lịch lễ khác nhau theo từng bang (`BW` vs `BE`).
- **Tài khoản:** `tobias.hoffmann` (`RESTAURANT_MANAGER`), `anna.mueller` (`EMPLOYEE`), `daniel.krueger` (`PAYROLL_OFFICER` · `BER-01` bang `BE`), `lukas.schneider` (`HR_OFFICER` · `STU-01` bang `BW`).
- **Các bước thực hiện:**
  1. Đăng nhập `tobias.hoffmann` và `anna.mueller`, kiểm tra thanh bên trái và thử gọi API qua Console:
     ```javascript
     fetch("/api/v1/allowances/branch-summary?branchId=2&from=2026-01-01&to=2026-12-31", { credentials: "include" }).then(r => console.log("summary:", r.status));
     fetch("/api/v1/allowances/calculate/1", { method: "POST", credentials: "include" }).then(r => console.log("calc:", r.status));
     ```
  2. Thử tương tự với tài khoản `FINANCE_APPROVER` / `AUDITOR` / `SYSTEM_ADMIN` thuần.
  3. Đăng nhập **`daniel.krueger`** (`BER-01` · bang `BE`) → vào **`Giờ công & phụ cấp`** → **`Phụ cấp SFN & Ngày lễ`** (`#allowances`) → chọn tab **`Lịch ngày lễ 16 Bang`** (mặc định theo bang `BE` hoặc chọn thủ công `BW`/`SN` và năm `2025..2028`).
  4. Đăng nhập **`lukas.schneider`** (`STU-01` · bang `BW`) → vào **`Phụ cấp SFN & Ngày lễ`** → tab **`Lịch ngày lễ 16 Bang`**.
- **Kết quả mong đợi:**
  - Bước 1–2: Tất cả các vai trò không có `HR_OFFICER` / `PAYROLL_OFFICER` bị chặn **`403 Forbidden`** ở `branch-summary` và `POST /calculate/{id}`. (`EMPLOYEE` chỉ xem được chi tiết phụ cấp bảng công của **chính mình** thông qua nút tại `#attendance`, không xem được bảng tổng hợp chi nhánh).
  - Bước 3 (`BER-01` / `BE`): Hiển thị đúng **10 ngày lễ bang Berlin** (có *Internationaler Frauentag* `08/03`, không có *Heilige Drei Könige* `06/01` hay *Fronleichnam*).
  - Bước 4 (`STU-01` / `BW`): Hiển thị đúng **12 ngày lễ bang Baden-Württemberg**.
- **Kiểm chứng MySQL Workbench:**
  ```sql
  SELECT state_code, COUNT(*) AS so_ngay_le
  FROM public_holidays
  WHERE YEAR(holiday_date) = 2026
  GROUP BY state_code;
  ```

#### **TC-F07-02 · Động cơ băm phân đoạn (`Time Splitting Engine`), Trần `50 €/h` (§3b EStG), Trần `25 €/h` (§1 SvEV) & Bảo vệ kỳ công**
- **Mục tiêu:** Kiểm chứng toàn bộ toán học tính phụ cấp SFN qua đêm Chủ nhật (`22:00` Chủ nhật → `05:00` Thứ Hai, nghỉ `01:00–01:30`), quy tắc xếp chồng (không cộng Chủ nhật + Lễ), trần miễn thuế `50 €/h` / miễn BHXH `25 €/h`, reset cờ `recalculation_required`, và chặn tính trên công chưa duyệt / đã khóa.
- **Điều kiện chuẩn bị dữ liệu (dùng `lukas.schneider` tại `STU-01` hoặc `daniel.krueger` tại `BER-01`):**
  - Chuẩn bị một nhân viên thuộc chi nhánh được quản lý có mức lương `APPROVED` bằng **`60,00 €/h`** (để kiểm chứng vượt cả hai ngưỡng trần `50 €/h` và `25 €/h`!).
  - Tạo 1 bảng công cho một **ngày Chủ nhật** chưa khóa với:
    - `actual_start`: **Chủ nhật `22:00` giờ Berlin**
    - `actual_end`: **Thứ Hai `05:00` giờ Berlin**
    - Bản ghi nghỉ trong `break_records`: **Thứ Hai `01:00` → `01:30`** (`duration_minutes = 30`, `actual_break_minutes = 30`)
    - Chuyển bảng công sang **`APPROVED`**, **`is_locked = 0`**, `recalculation_required = 1`.
- **Các bước thực hiện:**
  1. Thử bấm tính khi bảng công chưa duyệt (`PENDING_APPROVAL`) → kiểm tra mã lỗi.
  2. Sau khi bảng công đã **`APPROVED`** (`is_locked = 0`): mở **`Phụ cấp SFN & Ngày lễ`** (`#allowances`), chọn chi nhánh & khoảng ngày chứa Chủ nhật đó → bấm **`Xem phân đoạn`** để xem trước (`GET`) và kiểm tra DB lúc này xem `allowance_calculations` đã ghi chưa.
  3. Đóng modal → bấm icon **`Tái tính toán`** (`POST /api/v1/allowances/calculate/{timesheetId}`) trên dòng ca đó → mở lại **`Xem phân đoạn`** đọc mục **`Trace:`**.
  4. Kiểm chứng các con số chi tiết cho từng phân đoạn với lương gốc `60,00 €/h`.
  5. Vào `#reconciliation` khóa kỳ công chứa Chủ nhật này (`is_locked = 1`), sau đó quay lại `#allowances` (hoặc gọi `POST /api/v1/allowances/calculate/{timesheetId}`).
- **Kết quả mong đợi:**
  - Bước 1: Ca chưa `APPROVED` bị chặn **`409 Conflict`**.
  - Bước 2: Xem trước (`GET`) trả về phân đoạn tính toán đúng nhưng **chưa ghi** dữ liệu mới vào `work_time_segments` / `allowance_calculations`.
  - Bước 3–4 (Tính & Lưu thành công):
    - Hệ thống băm thành đúng **4 phân đoạn tính công** (loại bỏ chính xác khoảng nghỉ `01:00–01:30`):
      1. `22:00 – 00:00` (**120 phút = 2,0h**): `NIGHT 25%` + `SUNDAY 50%` = **`75%`** → Thực trả **`90,00 €`**, Miễn thuế §3b (trần `50€`) = **`75,00 €`**, Chịu thuế = **`15,00 €`**, Miễn BHXH SvEV (trần `25€`) = **`37,50 €`**.
      2. `00:00 – 01:00` (**60 phút = 1,0h**): `DEEP_NIGHT 40%` + `SUNDAY 50%` (Chủ nhật kéo dài đến `04:00` sáng Thứ Hai) = **`90%`** → Thực trả **`54,00 €`**, Miễn thuế = **`45,00 €`**, Chịu thuế = **`9,00 €`**, Miễn BHXH = **`22,50 €`**.
      3. `01:30 – 04:00` (**150 phút = 2,5h**): `DEEP_NIGHT 40%` + `SUNDAY 50%` = **`90%`** → Thực trả **`135,00 €`**, Miễn thuế = **`112,50 €`**, Chịu thuế = **`22,50 €`**, Miễn BHXH = **`56,25 €`**.
      4. `04:00 – 05:00` (**60 phút = 1,0h**): Hết khung đêm sâu & hết khung Chủ nhật → chỉ còn `NIGHT 25%` → Thực trả **`15,00 €`**, Miễn thuế = **`12,50 €`**, Chịu thuế = **`2,50 €`**, Miễn BHXH = **`6,25 €`**.
    - **Tổng cộng toàn ca:** Thực trả = **`294,00 €`**, Miễn thuế §3b EStG = **`245,00 €`**, Chịu thuế = **`49,00 €`**, Miễn BHXH §1 SvEV = **`122,50 €`**.
    - Trường `attendance_timesheets.recalculation_required` được reset từ `1` về **`0`**.
    - Mỗi phân đoạn lưu `calculation_trace_json` dạng `{"classification":"ESTG_3B_V2","rateId":...,"wageId":...,"minutes":...,"taxBaseCap":50,"socialBaseCap":25}`.
  - Bước 5: Khi `is_locked = 1`, nút tái tính toán trên UI bị vô hiệu hóa và gọi `POST /calculate/{id}` bị chặn **`409 Conflict`**.
- **Kiểm chứng MySQL Workbench:**
  ```sql
  SELECT ts.timesheet_id, ts.status, ts.is_locked, ts.recalculation_required
  FROM attendance_timesheets ts WHERE ts.timesheet_id = <timesheet_id>;

  SELECT segment_id, segment_start_utc, segment_end_utc, payable_minutes,
         is_night, is_deep_night, is_sunday, is_holiday, is_special_day, segment_type, classification_version
  FROM work_time_segments WHERE timesheet_id = <timesheet_id> ORDER BY segment_start_utc;

  SELECT calculation_id, segment_id, allowance_code, base_wage_eur, rate_percent, tax_exempt_percent,
         paid_amount_eur, tax_exempt_amount_eur, taxable_amount_eur, social_insurance_exempt_amount_eur, calculation_trace_json
  FROM allowance_calculations WHERE timesheet_id = <timesheet_id> ORDER BY calculation_id;
  ```

---

## 5. BẢNG KIỂM NGHIỆM THU TOÀN BỘ HỆ THỐNG

| Module | Mã TC | Kịch bản kiểm thử trọng tâm | Tài khoản đại diện | Trạng thái |
| :---: | :---: | :--- | :--- | :---: |
| Baseline | — | MySQL `ddl-auto=validate`, `mvnw test` (44/44), Vitest (22/22), Oxlint (0 warn/0 err) | Hệ thống | `[x] Đạt` |
| F00 | TC-F00-01 | Đăng nhập `EMPLOYEE` không qua MFA, UI VI/DE, Dark mode, thu hồi phiên | `anna.mueller` | `[ ] Đạt` |
| F00 | TC-F00-02 | Bắt buộc MFA 6 vai trò nhạy cảm (`403` vượt `MfaGate`), chặn replay OTP | `hr@atelier.local`, `lukas` | `[ ] Đạt` |
| F00 | TC-F00-03 | Khóa Brute-force 5 lần (`900s`), không tăng `failures` / gia hạn khóa từ lần 6 | `anna.mueller` | `[ ] Đạt` |
| F00 | TC-F00-04 | `SYSTEM_ADMIN` IAM: chặn `SOD-01`, chống tự khóa Admin, vô hiệu hóa user thu hồi phiên | `admin` | `[ ] Đạt` |
| F00 | TC-F00-05 | Chặn `RESTAURANT_MANAGER`/`HR_OFFICER` vào IAM; `AUDITOR`/`DPO` xem Audit đúng phạm vi | `tobias`, `auditor.test` | `[ ] Đạt` |
| F01 | TC-F01-01 | Tạo Pháp nhân, Chi nhánh mới (`WorkLocation` mặc định), Địa điểm | `admin` | `[ ] Đạt` |
| F01 | TC-F01-02 | Chỉ `SYSTEM_ADMIN` tạo Pháp nhân; Manager cô lập đúng chi nhánh của mình | `hr@atelier.local`, `tobias` | `[ ] Đạt` |
| F01 | TC-F01-03 | Chặn `SOD-05` trùng Quản lý, `SOD-04` xuyên Pháp nhân; điều chuyển giữ snapshot | `lukas.schneider` | `[ ] Đạt` |
| F02 | TC-F02-01 | Chặn `RESTAURANT_MANAGER` & `SYSTEM_ADMIN` thuần xem/sửa lương hợp đồng | `tobias`, `admin` thuần | `[ ] Đạt` |
| F02 | TC-F02-02 | Luật MiLoG 2026 (`>= 13,90 €/h`) & trần Minijob 2026 (`<= 603,00 €/tháng`) | `lukas.schneider` | `[ ] Đạt` |
| F02 | TC-F02-03 | Validate `WorkRestriction`; hiển thị nhân viên `hire_date` tương lai khi xếp lịch | `lukas.schneider` | `[ ] Đạt` |
| F02 | TC-F02-04 | CSV Import Dry-Run (`;`, `"..."`, `37,5`), kiểm nhiều lỗi cùng dòng, năm chưa cấu hình | `lukas.schneider` | `[ ] Đạt` |
| F03 | TC-F03-01 | Nhân viên chỉ thấy ca `PUBLISHED` của chính mình, ẩn ca nháp & ca đồng nghiệp | `anna.mueller` | `[ ] Đạt` |
| F03 | TC-F03-02 | Chặn `MuSchG` (`20:01–20:59`, CN, `>8.5h`), `JArbSchG`, `ArbZG §5` (nối sát `0m`), `§4`/`§3` | `lukas`, `tobias` | `[ ] Đạt` |
| F03 | TC-F03-03 | Công bố ca sinh `notifications`; xác nhận xóa ca nháp; chặn `409` xóa ca đã công bố | `lukas.schneider` | `[ ] Đạt` |
| F03 | TC-F03-04 | Đổi ca hiện tên đồng nghiệp, chặn trùng `409`, Manager chi nhánh khác `403`, duyệt đổi người | `anna`, `tobias`, `lukas` | `[ ] Đạt` |
| F04 | TC-F04-01 | Đồng hồ Berlin; nghỉ `< 60s` ghi đúng `0m` ở cả `break_records` và `timesheets` | `anna.mueller` | `[ ] Đạt` |
| F04 | TC-F04-02 | Chấm công ca đêm qua mốc `00:00` Berlin giữ nguyên trạng thái & check-out chuẩn | `markus.weber` | `[ ] Đạt` |
| F04 | TC-F04-03 | Chặn Employee `manual-entry`, chặn ngày đã khóa `409`, ca `7h` nghỉ `0m` sinh ngoại lệ §4 | `anna`, `tobias`, `lukas` | `[ ] Đạt` |
| F05 | TC-F05-01 | Cô lập chi nhánh màn hình Đối soát (`KAR-01` không rò rỉ `STU-01`) | `tobias`, `anna` | `[ ] Đạt` |
| F05 | TC-F05-02 | `SOD-03`: Chặn tuyệt đối tự duyệt công & tự duyệt đơn sửa giờ của chính mình | `tobias.hoffmann` | `[ ] Đạt` |
| F05 | TC-F05-03 | Đơn `<= 60m` vs `> 60m` (`HR_ESCALATED` Manager không duyệt/từ chối), đồng bộ `break_records` | `felix`, `tobias`, `admin` | `[ ] Đạt` |
| F05 | TC-F05-04 | Bắt buộc xử lý ngoại lệ trước duyệt; chặn khóa kỳ khi còn chờ `409`; khóa kỳ `is_locked = 1` | `lukas.schneider` | `[ ] Đạt` |
| F06 | TC-F06-01 | Chỉ HR cấp phép (trừ mình); hết hạn chuyển tiếp sau `31/03` (BUrlG); nhân viên không tự duyệt | `tobias`, `lukas`, `anna` | `[ ] Đạt` |
| F06 | TC-F06-02 | eAU EntgFG (`100%` vs `CHILD_SICK 0%`), bảo mật DSGVO, chặn trùng đơn phép/ốm `409` | `lukas`, `markus`, `tobias` | `[ ] Đạt` |
| F06 | TC-F06-03 | Nghỉ bù ArbZG §11 (`14d`/`56d`), chặn `409` ngày quá hạn/trùng lễ/ca/phép | `lukas`, `tobias` | `[ ] Đạt` |
| F07 | TC-F07-01 | Chặn Manager/Employee/Finance/Auditor/Admin thuần báo cáo/tính SFN; 10 lễ `BE` vs 12 lễ `BW` | `tobias`, `daniel`, `lukas` | `[ ] Đạt` |
| F07 | TC-F07-02 | Time Splitting CN qua đêm `22:00–05:00`, trần `50€`/`25€`, reset `recalculation_required`, khóa `409` | `lukas` / `daniel` | `[ ] Đạt` |

---

**Ghi chú nghiệm thu:**
- Kịch bản này phản ánh đúng 100% logic đã sửa lỗi và cấu trúc schema thực tế trong MySQL Workbench (`restaurant_hr_payroll_management`).
- Mọi sai khác (nếu có trong quá trình kiểm thử thủ công) ghi rõ mã `TC-F0x-yy`, tài khoản thực hiện, payload HTTP và ảnh chụp kết quả truy vấn MySQL Workbench để đối chiếu lại.
