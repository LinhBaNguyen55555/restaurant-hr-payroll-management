export type Role =
  | "SYSTEM_ADMIN"
  | "HR_OFFICER"
  | "RESTAURANT_MANAGER"
  | "EMPLOYEE"
  | "PAYROLL_OFFICER"
  | "FINANCE_APPROVER"
  | "AUDITOR"
  | "DPO";
export type Row = { id: string; version: number; createdAt: string };
export type User = {
  id: string;
  name: string;
  email: string;
  roles: Role[];
  mfaEnabled: boolean;
  mfaRequired: boolean;
  mfaVerified: boolean;
  legalEntityIds: string[];
  branchIds: string[];
};
export type Account = User &
  Row & { active: boolean; lastLogin: string | null };
export type LegalEntity = Row & {
  code: string;
  name: string;
  registrationNumber: string;
  address: string;
  active: boolean;
  restaurantRestExceptionEnabled?: boolean;
  minFreeSundaysPerYear?: number;
};
export type Branch = Row & {
  code: string;
  name: string;
  legalEntityId: string;
  city: string;
  address: string;
  stateCode: string;
  timezone: string;
  active: boolean;
  accent: string;
  latitude?: number | null;
  longitude?: number | null;
  geofenceRadiusMeters?: number;
  geofenceMode?: "WARN_ONLY" | "STRICT" | string;
};
export type WorkLocation = Row & {
  branchId: string;
  name: string;
  address: string;
  stateCode: string;
  timezone: string;
  active: boolean;
  latitude?: number | null;
  longitude?: number | null;
  geofenceRadiusMeters?: number;
  geofenceMode?: "WARN_ONLY" | "STRICT" | string;
};
export type Employee = Row & {
  name: string;
  position: string;
  homeBranchId: string;
};
export type Assignment = Row & {
  stateCode?: string;
  timezone?: string;
  addressSnapshot?: string;
  employeeId: string;
  branchId: string;
  workLocationId: string;
  validFrom: string;
  validTo: string | null;
  kind: string;
  reason: string;
};
export type ManagerAssignment = Row & {
  managerId: string;
  branchId: string;
  validFrom: string;
  validTo: string | null;
};
export type AuditEvent = Row & {
  actorName: string;
  action: string;
  target: string;
  branchId: string | null;
  detail: string;
};
export type Session = {
  id: string;
  agent: string;
  createdAt: string;
  current: boolean;
};
export type SodRule = {
  code: string;
  nameVi: string;
  nameDe: string;
  descriptionVi: string;
  descriptionDe: string;
  severity: "CRITICAL" | "HIGH" | "MEDIUM";
};
export type HolidayInfo = {
  name: string;
  nameVi: string;
  date: string;
  nationwide: boolean;
  states: string[];
};
export type SodMatrix = {
  rules: SodRule[];
  rolePermissions: Record<string, string[]>;
  incompatibleRoles: { roleA: string; roleB: string; reason: string }[];
};
export type Workspace = {
  user: User;
  permissions: string[];
  selfEmployeeId?: number | null;
  selfPostings?: { branchId: string; branchName: string; positionCode: string | null }[];
  entities: LegalEntity[];
  branches: Branch[];
  locations: WorkLocation[];
  employees: Employee[];
  assignments: Assignment[];
  managerAssignments: ManagerAssignment[];
  managerOptions: { id: string; name: string }[];
  users: Account[];
  audit: AuditEvent[];
  states: Record<string, string>;
  sodRules?: SodRule[];
  holidays?: HolidayInfo[];
};
let csrf = "";
export class ApiError extends Error {
  status: number;
  constructor(message: string, status: number) {
    super(message);
    this.status = status;
  }
}

export function translateErrorMessage(message: string): string {
  const isVi = (() => {
    try {
      return localStorage.getItem("atelier_language") === "vi";
    } catch {
      return false;
    }
  })();
  if (!message) return message;
  const m = message.trim();

  if (!isVi) {
    const viToDe: Array<[string, string]> = [
      ["Quá nhiều lần thử", "Zu viele Anmeldeversuche. Bitte in 15 Minuten erneut versuchen."],
      ["Bạn đang trong ca làm việc", "Sie sind bereits eingestempelt. Bitte zuerst ausstempeln."],
      ["Bạn chưa thực hiện Check-in", "Bitte zuerst einstempeln."],
      ["Bạn phải Check-in vào ca trước khi bấm nghỉ giải lao", "Bitte zuerst zur Schicht einstempeln."],
      ["Bạn đang trong thời gian nghỉ giải lao", "Eine Pause läuft bereits."],
      ["Không có phiên nghỉ giải lao nào đang diễn ra", "Keine laufende Pause gefunden."],
      ["Cần có ca đã công bố khi làm việc tại nhiều chi nhánh", "Bei mehreren Standorten wird eine veröffentlichte Schicht benötigt."],
      ["Chưa có phân công chi nhánh hiệu lực", "Keine gültige Standortzuweisung gefunden."],
      ["Kỳ công đến ngày này đã được chốt khóa", "Der Abrechnungszeitraum bis zu diesem Datum ist bereits gesperrt."],
      ["Khoảng giờ đã có bảng công", "Für diesen Zeitraum existiert bereits ein Stundennachweis."],
      ["Khoảng giờ đề nghị điều chỉnh trùng với bảng công khác", "Der beantragte Zeitraum überschneidet sich mit einem anderen Nachweis."],
      ["Giờ mới sau điều chỉnh trùng với bảng công khác", "Die neue Zeit überschneidet sich mit einem anderen Stundennachweis."],
      ["Bảng công đã có yêu cầu đang chờ xử lý", "Für diesen Nachweis liegt bereits ein offener Änderungsantrag vor."],
      ["Chưa thay đổi giờ công hoặc giờ nghỉ", "Keine Änderung an Arbeits- oder Pausenzeit festgestellt."],
      ["Vi phạm quy tắc SoD", "SoD-Verstoß: Eigene Anträge oder Nachweise dürfen nicht selbst genehmigt werden."],
      ["Vi phạm SoD", "SoD-Verstoß: Eigene Ausnahmen dürfen nicht selbst gelöst werden."],
      ["quy tắc SoD", "SoD-Verstoß: Sie dürfen eigene Anträge nicht selbst bearbeiten."],
      ["chênh lệch thời gian > 60 phút", "Abweichung > 60 Minuten erfordert eine Genehmigung durch HR oder Admin."],
      ["Cần duyệt mọi bảng công của kỳ trước khi khóa", "Alle Nachweise müssen vor der Periodensperre genehmigt sein."],
      ["Bảng công chưa đủ điều kiện duyệt", "Nachweis ist nicht genehmigungsfähig (offene Ausnahmen oder unvollständig)."],
      ["Bảng công đang có yêu cầu điều chỉnh chờ duyệt", "Offener Änderungsantrag muss zuerst bearbeitet werden."],
      ["Vi phạm luật lao động Đức", "Verstoß gegen deutsches Arbeitsrecht (ArbZG/JArbSchG/MuSchG)."],
      ["Giờ kết thúc ca phải sau giờ bắt đầu", "Schichtende muss nach Schichtbeginn liegen."],
      ["Nhân viên có lịch nghỉ trùng ca", "Überschneidung mit genehmigtem Urlaub oder Krankmeldung."],
      ["Nhân viên có ngày nghỉ bù ArbZG trùng ca", "Überschneidung mit gesetzlichem Ersatzruhetag (ArbZG §11)."],
      ["Chỉ có thể xóa ca nháp", "Nur Entwurfsschichten können gelöscht werden."],
      ["Không thể công bố lịch do có vi phạm luật lao động Đức", "Veröffentlichung wegen verbindlicher Arbeitsrechtsverstöße (Blocker) blockiert."],
      ["Bạn chỉ có thể yêu cầu đổi ca của chính mình", "Schichttausch kann nur für eigene veröffentlichte Schichten beantragt werden."],
      ["Không thể yêu cầu đổi ca đã bắt đầu", "Bereits begonnene oder vergangene Schichten können nicht getauscht werden."],
      ["Ca làm việc này đã phát sinh dữ liệu chấm công", "Für diese Schicht liegen bereits Zeiterfassungsdaten vor."],
      ["Không thể phê duyệt đổi ca", "Schichttausch verstößt gegen Arbeitszeit- oder Schutzvorschriften."],
      ["Không thể tự phê duyệt yêu cầu đổi ca", "Eigene Tauschanfragen können nicht selbst genehmigt werden."],
      ["Ca làm việc này đang có yêu cầu đổi ca chờ duyệt", "Für diese Schicht liegt bereits eine offene Tauschanfrage vor."],
      ["Không tìm thấy nhân viên", "Mitarbeitendenprofil nicht gefunden."],
      ["Không tìm thấy bảng", "Stundennachweis nicht gefunden."],
      ["Khoảng ngày không có ngày làm việc", "Der Zeitraum enthält keine abrechenbaren Arbeitstage."],
      ["Số ngày yêu cầu vượt số dư phép hiệu lực", "Beantragte Tage übersteigen das gültige Resturlaubskontingent."],
      ["Chưa có số dư phép năm đã duyệt", "Kein genehmigtes Jahresurlaubskontingent für dieses Jahr vorhanden."],
      ["Ngày nghỉ bù phải là ngày làm việc từ Thứ 2 đến Thứ 7", "Ersatzruhetag muss ein Werktag (Mo–Sa) sein, kein Sonntag."],
      ["Không thể chọn ngày lễ làm ngày nghỉ bù", "Ein Feiertag kann nicht als Ersatzruhetag gewählt werden."],
      ["Ngày nghỉ bù bị trùng với lịch nghỉ", "Der gewählte Ersatzruhetag überschneidet sich mit einer Abwesenheit."],
      ["Ngày nghỉ bù phải sau ngày làm việc", "Ersatzruhetag muss nach dem Arbeitstag, innerhalb der Frist und schichtfrei sein."],
      ["Thu nhập dự kiến vượt quá trần Minijob", "Voraussichtlicher Monatsverdienst überschreitet die Minijob-Grenze."],
      ["Lương tháng quy đổi giờ thấp hơn lương tối thiểu", "Umgerechneter Stundenlohn liegt unter dem gesetzlichen Mindestlohn (MiLoG)."],
      ["Chỉ tính phụ cấp cho bảng công đã duyệt và chưa khóa", "SFN-Zuschläge können nur für genehmigte, ungesperrte Nachweise berechnet werden."],
      ["Thiếu khoảng nghỉ", "Pausenzeitraum nicht erfasst."],
      ["Thiếu thời điểm bắt đầu hoặc kết thúc nghỉ", "Pausenbeginn/-ende fehlen für die SFN-Segmentierung."],
      ["Nhân viên không ở trạng thái đang làm việc", "Mitarbeitender ist nicht im aktiven Beschäftigungsstatus."],
      ["Không tìm thấy chi nhánh", "Standort nicht gefunden."],
      ["Vị trí GPS hiện tại cách", "Aktueller GPS-Standort liegt außerhalb des zulässigen Geofence-Radius."],
      ["yêu cầu bật GPS chính xác", "Dieser Standort erfordert ein aktives GPS-Signal (Genauigkeit <= 300 m)."],
      ["Tọa độ GPS phải có đầy đủ latitude và longitude", "GPS-Koordinaten müssen sowohl Breiten- als auch Längengrad enthalten."],
      ["Tọa độ GPS không hợp lệ", "Ungültige GPS-Koordinaten."],
      ["Vui lòng đồng ý điều khoản sinh trắc học", "Bitte zuerst der DSGVO Art. 9 Einwilligung zur Gesichtserfassung zustimmen."],
      ["Chưa vượt qua kiểm tra thực thể sống", "Liveness-Prüfung nicht bestanden. Bitte blinzeln oder den Kopf leicht bewegen."],
      ["Cần cung cấp 1–5 mẫu vector", "Bitte 1–5 gültige Gesichtsmerkmalsvektoren (128D) übermitteln."],
      ["Nhân viên chưa có mẫu khuôn mặt hợp lệ", "Mitarbeitende hat noch kein gültiges, eingewilligtes Gesichtsprofil."],
      ["Trạng thái hồ sơ sinh trắc học không thể kích hoạt", "Status des Biometrie-Profils erlaubt keine Aktivierung."],
      ["Vi phạm SoD: Không thể tự phê duyệt hồ sơ khuôn mặt", "SoD-Verstoß: Eigenes Biometrie-Profil darf nicht selbst genehmigt werden."],
      ["Thời điểm đồng bộ offline không được nằm trong tương lai", "Offline-Zeitstempel darf nicht in der Zukunft liegen."],
      ["Sự kiện offline quá 7 ngày", "Offline-Buchung ist älter als 7 Tage. Bitte Änderungsantrag über den Abgleich stellen."],
      ["Số Chủ nhật nghỉ tối thiểu phải trong khoảng 0–52", "Mindestzahl freier Sonntage muss zwischen 0 und 52 liegen."],
      ["Vui lòng nhập đầy đủ cả vĩ độ (latitude) và kinh độ (longitude)", "Bitte sowohl Breitengrad (Latitude) als auch Längengrad (Longitude) angeben."],
      ["Bán kính Geofence phải nằm trong khoảng 20–5000 mét", "Geofence-Radius muss zwischen 20 und 5000 Metern liegen."],
      ["Chế độ Geofence phải là WARN_ONLY hoặc STRICT", "Geofence-Modus muss WARN_ONLY oder STRICT sein."],
    ];
    for (const [prefix, deText] of viToDe) {
      if (m.includes(prefix)) return deText;
    }
    return message;
  }

  const deToVi: Array<[string, string]> = [
    ["Zu viele Versuche", "Quá nhiều lần thử đăng nhập. Vui lòng thử lại sau 15 phút."],
    ["in 15 Minuten", "Quá nhiều lần thử đăng nhập. Vui lòng thử lại sau 15 phút."],
    ["Anmeldung nicht möglich", "Đăng nhập không thành công. Vui lòng kiểm tra lại tài khoản hoặc mật khẩu."],
    ["Zugangsdaten prüfen", "Đăng nhập không thành công. Vui lòng kiểm tra lại tài khoản hoặc mật khẩu."],
    ["Bitte anmelden", "Vui lòng đăng nhập để tiếp tục."],
    ["Zugriff verweigert", "Từ chối truy cập hoặc phiên làm việc đã hết hạn. Vui lòng tải lại trang."],
    ["Sicherheitstoken abgelaufen", "Từ chối truy cập hoặc phiên làm việc đã hết hạn. Vui lòng tải lại trang."],
    ["Zwei-Faktor", "Vui lòng hoàn tất xác thực 2 bước (MFA) trước khi truy cập."],
    ["Das Enddatum liegt vor dem Startdatum", "Ngày kết thúc không được trước ngày bắt đầu."],
    ["Bitte ein gültiges Bundesland wählen", "Vui lòng chọn một vùng bang hợp lệ của Đức."],
    ["Für deutsche Standorte ist Europe/Berlin erforderlich", "Múi giờ bắt buộc cho các cơ sở tại Đức là Europe/Berlin."],
    ["Link ungültig oder abgelaufen", "Liên kết đặt lại mật khẩu không hợp lệ hoặc đã hết hạn."],
    ["Bestätigung nicht möglich", "Không thể xác nhận thao tác. Mật khẩu không chính xác."],
    ["Bitte einen neuen gültigen Authenticator-Code verwenden", "Mã Authenticator không đúng hoặc đã hết hạn. Vui lòng thử mã mới."],
    ["Bitte zuerst die aktiven Niederlassungen deaktivieren", "Vui lòng dừng hoạt động tất cả chi nhánh trực thuộc trước khi ngừng pháp nhân."],
    ["Die Passwörter stimmen nicht überein", "Mật khẩu xác nhận không khớp."],
    ["Keine Verbindung zum Server", "Không thể kết nối đến máy chủ. Vui lòng kiểm tra lại Backend."],
    ["Server nicht erreichbar", "Không thể kết nối đến máy chủ. Vui lòng kiểm tra lại Backend."],
    ["Die Anfrage konnte nicht verarbeitet werden", "Yêu cầu không thể xử lý được. Vui lòng thử lại sau."],
    ["Die Rechtseinheit einer bestehenden Niederlassung kann nicht geändert werden", "Không thể thay đổi pháp nhân của một chi nhánh đã tồn tại."],
    ["Die Rechtseinheit ist inaktiv", "Pháp nhân hiện đang ngừng hoạt động."],
    ["Die Niederlassung ist inaktiv", "Chi nhánh hiện đang ngừng hoạt động."],
    ["Standorte können nicht in eine andere Niederlassung verschoben werden", "Không thể chuyển địa điểm làm việc sang một chi nhánh khác."],
    ["Bitte eine aktive Restaurantleitung wählen", "Vui lòng chọn một quản lý nhà hàng đang hoạt động."],
    ["Für diesen Zeitraum ist bereits eine Leitung zugeordnet", "Trong khoảng thời gian này đã có quản lý được bổ nhiệm cho chi nhánh."],
    ["Ein Wechsel der Rechtseinheit benötigt einen gesonderten Vertragsprozess", "Điều chuyển sang pháp nhân khác cần quy trình hợp đồng riêng biệt."],
    ["Bitte einen aktiven Standort dieser Niederlassung wählen", "Vui lòng chọn một địa điểm làm việc đang hoạt động thuộc chi nhánh này."],
    ["überlappende Zuordnung", "Nhân sự này đang có một đợt phân công trùng thời gian. Vui lòng kết thúc đợt phân công hiện tại trước (đặt ngày kết thúc ở đợt cũ rồi tạo đợt mới từ ngày kế tiếp)."],
    ["Ein beendeter Zeitraum kann nicht überschrieben werden", "Khoảng thời gian đã kết thúc không thể ghi đè."],
    ["Bitte ein initiales Passwort angeben", "Vui lòng nhập mật khẩu khởi tạo."],
    ["Das eigene Administratorkonto darf hier nicht gesperrt oder herabgestuft werden", "Không thể tự khóa hoặc hạ quyền tài khoản quản trị đang đăng nhập."],
    ["Funktionstrennung (SoD)", "Phân tách nhiệm vụ (SoD): Hai vai trò Kế toán tiền lương và Duyệt chi tài chính không được gán cùng một tài khoản."],
    ["Aktuelles Passwort ist nicht korrekt", "Mật khẩu hiện tại không chính xác."],
    ["Das neue Passwort muss sich vom bisherigen Passwort unterscheiden", "Mật khẩu mới phải khác mật khẩu hiện tại."],
    ["Das Passwort muss 12 bis 72 Zeichen enthalten", "Mật khẩu phải dài từ 12 đến 72 ký tự và không chỉ gồm khoảng trắng."],
    ["Das Passwort ist zu lang", "Mật khẩu quá dài (tối đa 72 ký tự)."],
    ["Dieser Datensatz wurde geändert", "Dữ liệu này đã được thay đổi trước đó. Vui lòng đóng hộp thoại và tải lại trang."],
    ["Datensatz nicht gefunden", "Không tìm thấy dữ liệu."],
    ["Für diese Aktion fehlt die Berechtigung", "Tài khoản không đủ quyền thực hiện thao tác này."],
    ["Einrichtung abgelaufen", "Phiên thiết lập đã hết hạn. Vui lòng thực hiện lại."],
    ["Der Code ist ungültig oder bereits verwendet", "Mã xác thực không đúng hoặc đã được sử dụng. Vui lòng thử mã kế tiếp."],
    ["Das Konto ist deaktiviert", "Tài khoản đã ngừng hoạt động. Vui lòng liên hệ quản trị viên."],
    ["Der Code oder die E-Mail existiert bereits", "Mã hoặc email đã tồn tại, hoặc dữ liệu vừa bị thay đổi. Vui lòng tải lại trang."],
    ["Die Eingaben sind unvollständig oder ungültig", "Dữ liệu nhập chưa đầy đủ hoặc không hợp lệ."],
    ["Ungültiges Jahr", "Năm không hợp lệ."],
    ["Ungültiges Bundesland", "Vùng bang không hợp lệ."],
    ["Ungültiger Zeitraum", "Khoảng thời gian không hợp lệ."],
    ["Anfrage nicht möglich", "Không thể thực hiện yêu cầu."],
  ];
  for (const [deSnippet, viText] of deToVi) {
    if (m.includes(deSnippet)) return viText;
  }

  if (m.includes("Bitte das Feld „") && m.includes("“ prüfen")) {
    const fieldMatch = m.match(/Bitte das Feld „(.*?)“ prüfen/);
    const field = fieldMatch ? fieldMatch[1] : "";
    const fieldNameVi: Record<string, string> = {
      email: "Email hoặc Tên tài khoản",
      password: "Mật khẩu",
      currentPassword: "Mật khẩu hiện tại",
      newPassword: "Mật khẩu mới (tối thiểu 12 ký tự)",
      confirmPassword: "Xác nhận mật khẩu mới",
      name: "Tên",
      code: "Mã",
      address: "Địa chỉ",
      city: "Thành phố",
      stateCode: "Bang",
      timezone: "Múi giờ",
      validFrom: "Ngày bắt đầu",
      validTo: "Ngày kết thúc",
      reason: "Lý do",
      token: "Mã xác nhận",
    };
    return `Vui lòng kiểm tra lại trường: ${fieldNameVi[field] || field}.`;
  }

  return message;
}

let csrfPromise: Promise<string> | null = null;

async function ensureCsrfToken(forceRefresh = false): Promise<string> {
  if (forceRefresh) {
    csrf = "";
    csrfPromise = null;
  }
  if (csrf) return csrf;
  if (!csrfPromise) {
    csrfPromise = (async () => {
      const r = await fetch("/api/v1/auth/csrf", { credentials: "same-origin" });
      if (!r.ok) {
        csrfPromise = null;
        throw new ApiError(translateErrorMessage("Server nicht erreichbar."), r.status);
      }
      const data = await r.json();
      csrf = data.token;
      csrfPromise = null;
      return csrf;
    })();
  }
  return csrfPromise;
}

export async function api<T>(
  path: string,
  method = "GET",
  body?: unknown,
  retried = false,
): Promise<T> {
  try {
    const token = method !== "GET" ? await ensureCsrfToken() : "";
    const r = await fetch(`/api/v1${path}`, {
      method,
      credentials: "same-origin",
      headers: {
        "Content-Type": "application/json",
        ...(method !== "GET" ? { "X-XSRF-TOKEN": token } : {}),
      },
      ...(body !== undefined ? { body: JSON.stringify(body) } : {}),
    });
    const data = await r.json().catch(() => ({}));
    if (!r.ok) {
      if (r.status === 403) {
        const rawMsg = String(data.message || "");
        const likelyCsrf = method !== "GET" && !retried && (!rawMsg || rawMsg.includes("Sicherheitstoken") || rawMsg.includes("CSRF"));
        if (likelyCsrf) {
          csrf = "";
          await ensureCsrfToken(true);
          return api<T>(path, method, body, true);
        }
      }
      const raw = data.message || "Die Anfrage konnte nicht verarbeitet werden.";
      throw new ApiError(
        translateErrorMessage(raw),
        r.status,
      );
    }
    return data as T;
  } catch (e) {
    if (e instanceof ApiError) throw e;
    throw new ApiError(
      translateErrorMessage("Keine Verbindung zum Server. Bitte Backend starten und erneut versuchen."),
      0,
    );
  }
}
export const roleLabels: Record<Role, string> = {
  SYSTEM_ADMIN: "Systemadministration",
  HR_OFFICER: "Personalverwaltung",
  RESTAURANT_MANAGER: "Restaurantleitung",
  EMPLOYEE: "Mitarbeitende",
  PAYROLL_OFFICER: "Entgeltabrechnung",
  FINANCE_APPROVER: "Finanzfreigabe",
  AUDITOR: "Revision",
  DPO: "Datenschutz",
};
export const today = () =>
  new Intl.DateTimeFormat("sv-SE", { timeZone: "Europe/Berlin" }).format(
    new Date(),
  );
export const activeOn = (
  a: { validFrom: string; validTo: string | null },
  date = today(),
) => a.validFrom <= date && (!a.validTo || a.validTo >= date);
export const dateDE = (s: string | null | undefined, lang: "vi" | "de" = "de") =>
  s
    ? new Intl.DateTimeFormat(lang === "vi" ? "vi-VN" : "de-DE", {
        timeZone: "Europe/Berlin",
        day: "2-digit",
        month: "2-digit",
        year: "numeric",
      }).format(new Date(s.length === 10 ? `${s}T12:00:00Z` : s))
    : (lang === "vi" ? "Không thời hạn" : "Unbefristet");

const AUDIT_TEXT_VI: Record<string, string> = {
  "Sitzung gestartet": "Đăng nhập phiên làm việc",
  "Sitzung beendet": "Đăng xuất phiên làm việc",
  "Authenticator bestätigt": "Đã xác thực TOTP Authenticator",
  "Passwort aktualisiert": "Đã cập nhật mật khẩu",
  "Stammzuordnung": "Phân công mặc định",
};

export function translateAuditDetail(detail: string | null | undefined, lang: "vi" | "de"): string {
  if (!detail) return "";
  if (lang !== "vi") return detail;
  if (AUDIT_TEXT_VI[detail]) return AUDIT_TEXT_VI[detail];
  return detail
    .replace(" · Standort eingerichtet", " · Đã thiết lập chi nhánh")
    .replace("Atelier Arbeitsbereich eingerichtet", "Đã thiết lập không gian Atelier");
}
export const initials = (name: string) =>
  name
    .split(" ")
    .map((n) => n[0])
    .slice(0, 2)
    .join("");

// --- F02 & F03 TYPES ---

export type EmployeeDto = {
  employeeId: number;
  employeeCode: string;
  legalEntityId: string;
  firstName: string;
  lastName: string;
  displayName: string;
  dateOfBirth: string | null;
  email: string;
  hireDate: string;
  terminationDate: string | null;
  employmentStatus: string;
  positionId: number | null;
  positionCode: string | null;
  positionNameDe: string | null;
  positionNameEn: string | null;
  branchId: string | null;
  branchName: string | null;
  contractType: string | null;
  payType: string | null;
  weeklyHours: number | null;
  currentHourlyWage: number | null;
  currentMonthlyWage: number | null;
  activeRestrictions: string[];
};

export type EmploymentContract = {
  contractId: number;
  employeeId: number;
  contractNumber: string;
  contractType: string;
  payType: string;
  startDate: string;
  endDate: string | null;
  standardWeeklyMinutes: number;
  collectiveAgreementReference?: string;
  status: string;
};

export type WageRate = {
  wageRateId: number;
  contractId: number;
  validFrom: string;
  validTo: string | null;
  grossHourlyEur: number | null;
  grossMonthlyEur: number | null;
  sfnApprovedHourlyBaseEur?: number | null;
  currencyCode: string;
  approvalStatus: string;
};

export type WorkRestriction = {
  restrictionId: number;
  employeeId: number;
  restrictionType: string;
  validFrom: string;
  validTo: string | null;
  maxDailyMinutes: number | null;
  maxWeeklyMinutes: number | null;
  allowNightShift: boolean;
  allowSunday: boolean;
  schedulingRuleSummary: string;
  confidentialNotes?: string;
};

export type EmployeeDetailDto = {
  profile: EmployeeDto | null;
  contracts: EmploymentContract[];
  wageRates: WageRate[];
  restrictions: WorkRestriction[];
};

export type PositionItem = {
  positionId: number;
  positionCode: string;
  positionNameDe: string;
  positionNameEn: string;
  active: boolean;
};

export type ShiftTemplate = {
  templateId: number;
  branchId: string;
  templateCode: string;
  templateName: string;
  localStartTime: string;
  localEndTime: string;
  endsNextDay: boolean;
  defaultBreakMinutes: number;
  requiredHeadcount?: number;
};

export type Shift = {
  shiftId: number;
  employeeId: number | null;
  employeeCode: string;
  employeeName: string;
  branchId: string;
  workLocationId?: string | null;
  workLocationName?: string | null;
  templateId: number | null;
  templateName: string | null;
  plannedStartUtc: string;
  plannedEndUtc: string;
  plannedBreakMinutes: number;
  status: "DRAFT" | "OPEN" | "PUBLISHED" | "CANCELLED" | "LEAVE_APPROVED" | "SICK_LEAVE";
  publishedAtUtc: string | null;
  versionNumber: number;
  lastChangeReason?: string | null;
  durationMinutes: number;
  isSunday: boolean;
  positionName: string | null;
};

export type ShiftRevision = {
  revisionId: number;
  shiftId: number;
  branchId: string;
  versionNumber: number;
  actionType: string;
  changedByUserId: string | null;
  changeReason: string | null;
  previousStartUtc: string | null;
  previousEndUtc: string | null;
  previousEmployeeId: number | null;
  newStartUtc: string | null;
  newEndUtc: string | null;
  newEmployeeId: number | null;
  createdAtUtc: string;
};

export type ShiftClaimRequest = {
  claimId: number;
  shiftId: number;
  branchId: string;
  workLocationName: string | null;
  plannedStartUtc: string | null;
  plannedEndUtc: string | null;
  plannedBreakMinutes: number | null;
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  status: "PENDING_MANAGER" | "APPROVED" | "REJECTED" | "CANCELLED";
  note: string | null;
  reviewedByUserId: string | null;
  decisionNotes: string | null;
  reviewedAtUtc: string | null;
  createdAtUtc: string;
};

export type LaborLawViolation = {
  code: string;
  severity: "BLOCKER" | "WARNING";
  messageVi: string;
  messageDe: string;
  legalBasis: string;
  employeeId: number;
  shiftId: number;
};

export type LaborLawCheckSummary = {
  validForPublish: boolean;
  blockerCount: number;
  warningCount: number;
  violations: LaborLawViolation[];
};

export type PublishResult = {
  publishedShiftCount: number;
  versionNumber: number;
  success: boolean;
  messageVi: string;
  messageDe: string;
  warnings: LaborLawViolation[];
};

export type ShiftSwapRequest = {
  swapRequestId: number;
  sourceShiftId: number;
  targetEmployeeId: number;
  targetEmployeeName?: string | null;
  requestedByEmployeeId: number;
  requestedByEmployeeName?: string | null;
  reason: string;
  status: "PENDING" | "APPROVED" | "REJECTED" | "CANCELLED";
  reviewedByUserId: string | null;
  createdAtUtc: string;
};

export type ImportError = {
  lineNumber: number;
  fieldName: string;
  errorMessageVi: string;
  errorMessageDe: string;
  rawValue: string;
};

export type ImportResult = {
  jobId: number | null;
  dryRun: boolean;
  totalRows: number;
  successRows: number;
  errorRows: number;
  status: string;
  errors: ImportError[];
};

// --- F04 & F05: ATTENDANCE & RECONCILIATION TYPES ---

export type GeofenceTarget = {
  branchId: string;
  branchName: string;
  workLocationId: string | null;
  locationName: string | null;
  latitude: number | null;
  longitude: number | null;
  radiusMeters: number;
  mode: "WARN_ONLY" | "STRICT" | string;
};

export type AttendanceStatus = {
  isCheckedIn: boolean;
  isOnBreak: boolean;
  timesheetId: number | null;
  employeeId: number;
  employeeName: string;
  actualStartUtc: string | null;
  breakStartUtc: string | null;
  currentBreakMinutes: number;
  workedMinutes: number;
  currentShiftId: number | null;
  shiftInfo: string | null;
  geofenceTarget?: GeofenceTarget | null;
  faceProfileStatus?: string | null;
};

export type BreakRecord = {
  breakId: number;
  breakType: string;
  startTimeUtc: string;
  endTimeUtc: string | null;
  durationMinutes: number;
};

export type AttendanceException = {
  exceptionId: number;
  timesheetId: number;
  exceptionType: string;
  severity: "INFO" | "WARNING" | "CRITICAL";
  descriptionVi: string;
  descriptionDe: string;
  status: "OPEN" | "RESOLVED" | "DISMISSED";
  resolutionNotes: string | null;
};

export type Timesheet = {
  timesheetId: number;
  employeeId: number;
  employeeName: string;
  employeeCode: string;
  positionName: string;
  branchId: string;
  shiftId: number | null;
  workDate: string;
  plannedStartUtc: string | null;
  plannedEndUtc: string | null;
  plannedBreakMinutes: number;
  actualStartUtc: string | null;
  actualEndUtc: string | null;
  actualBreakMinutes: number;
  workedMinutes: number;
  lateMinutes: number;
  earlyDepartureMinutes: number;
  overtimeMinutes: number;
  status: "OPEN" | "PENDING_APPROVAL" | "APPROVED" | "REJECTED" | "LOCKED";
  hasException: boolean;
  isLocked: boolean;
  checkinLatitude?: number | null;
  checkinLongitude?: number | null;
  checkinAccuracyMeters?: number | null;
  checkinDistanceMeters?: number | null;
  checkinGeofenceStatus?: string | null;
  checkinFaceStatus?: string | null;
  checkinFaceScore?: number | null;
  checkinLivenessVerified?: boolean;
  checkoutLatitude?: number | null;
  checkoutLongitude?: number | null;
  checkoutAccuracyMeters?: number | null;
  checkoutDistanceMeters?: number | null;
  checkoutGeofenceStatus?: string | null;
  checkoutFaceStatus?: string | null;
  checkoutFaceScore?: number | null;
  checkoutLivenessVerified?: boolean;
  breaks: BreakRecord[];
  exceptions: AttendanceException[];
};

export type ReconciliationKpi = {
  totalTimesheets: number;
  totalWorkedMinutes: number;
  totalOvertimeMinutes: number;
  totalLateMinutes: number;
  openExceptionsCount: number;
  pendingRequestsCount: number;
  approvedTimesheetsCount: number;
};

export type ReconciliationItem = {
  timesheetId: number;
  employeeId: number;
  employeeName: string;
  employeeCode: string;
  positionName: string;
  branchId: string;
  workDate: string;
  plannedStartUtc: string | null;
  plannedEndUtc: string | null;
  plannedBreakMinutes: number;
  actualStartUtc: string | null;
  actualEndUtc: string | null;
  actualBreakMinutes: number;
  workedMinutes: number;
  deltaMinutes: number;
  lateMinutes: number;
  earlyDepartureMinutes: number;
  overtimeMinutes: number;
  status: "OPEN" | "PENDING_APPROVAL" | "APPROVED" | "REJECTED" | "LOCKED";
  hasException: boolean;
  isLocked: boolean;
  recalculationRequired: boolean;
  checkinDistanceMeters?: number | null;
  checkinGeofenceStatus?: string | null;
  checkinFaceStatus?: string | null;
  checkinFaceScore?: number | null;
  checkoutDistanceMeters?: number | null;
  checkoutGeofenceStatus?: string | null;
  checkoutFaceStatus?: string | null;
  checkoutFaceScore?: number | null;
  exceptions: AttendanceException[];
};

export type AttendanceChangeRequest = {
  requestId: number;
  timesheetId: number;
  employeeId: number;
  employeeName: string;
  employeeCode: string;
  currentStartUtc: string | null;
  currentEndUtc: string | null;
  currentBreakMinutes: number;
  requestedStartUtc: string | null;
  requestedEndUtc: string | null;
  requestedBreakMinutes: number | null;
  reason: string;
  evidenceUrl: string | null;
  deltaMinutes: number;
  requiresHrEscalation: boolean;
  status: "PENDING" | "HR_ESCALATED" | "APPROVED" | "REJECTED";
  decisionNotes: string | null;
  decidedByUserId: string | null;
  decidedAtUtc: string | null;
  createdAtUtc: string;
};

// --- F06 & F07 TYPES ---

export type LeaveType = {
  leaveTypeId: number;
  leaveCode: string;
  nameDe: string;
  nameVi: string;
};

export type LeaveBalance = {
  balanceId: number;
  employeeId: number;
  employeeName: string;
  employeeCode: string;
  leaveYear: number;
  leaveTypeId: number;
  leaveTypeName: string;
  entitledDays: number;
  carriedDays: number;
  usedDays: number;
  remainingDays: number;
  expiryDate: string | null;
  approvalStatus?: string;
};

export type LeaveRequest = {
  leaveRequestId: number;
  employeeId: number;
  employeeName: string;
  employeeCode: string;
  leaveTypeId: number;
  leaveTypeCode: string;
  leaveTypeName: string;
  startDate: string;
  endDate: string;
  requestedDays: number;
  dayFraction?: "FULL_DAY" | "HALF_DAY_AM" | "HALF_DAY_PM";
  reason: string;
  status: "PENDING" | "APPROVED" | "REJECTED" | "CANCEL_REQUESTED" | "CANCELLED";
  reviewNotes: string | null;
  reviewedByName: string | null;
  reviewedAtUtc: string | null;
  cancelReason?: string | null;
  cancelledByUserId?: string | null;
  cancelledAtUtc?: string | null;
  createdAtUtc: string;
};

export type SicknessAbsence = {
  absenceId: number;
  employeeId: number;
  employeeName: string;
  employeeCode: string;
  startDate: string;
  endDate: string;
  durationDays?: number;
  confidentialDocumentRef: string | null;
  hasMedicalCertificate: boolean;
  certificateDate?: string | null;
  isContinuedPayEligible: boolean;
  isChildSickLeave: boolean;
  grossPayImpactPercent?: number;
  verificationStatus: string;
  notes?: string | null;
  createdAtUtc: string;
};

export type CompensatoryRest = {
  restId: number;
  employeeId: number;
  employeeName: string;
  employeeCode?: string;
  branchId?: string;
  relatedWorkDate: string;
  restKind: "SUNDAY_COMPENSATION" | "HOLIDAY_COMPENSATION" | "REST_10H_COMPENSATION";
  deadlineDate: string;
  status: string;
  restDate: string | null;
  policyReference?: string;
  notes?: string | null;
  daysUntilDeadline: number;
  isOverdue: boolean;
};

export type NotificationItem = {
  notificationId: number;
  recipientUserId: number;
  notificationType: string;
  title: string;
  message: string;
  status: string;
  createdAtUtc: string;
};

export type PublicHoliday = {
  holidayId: number;
  stateCode: string;
  holidayDate: string;
  holidayCode: string;
  holidayNameDe: string;
  holidayNameVi: string;
  isStatutory: boolean;
};

export type SegmentCalculation = {
  segmentId: number | null;
  timesheetId: number;
  segmentStartBerlin: string;
  segmentEndBerlin: string;
  payableMinutes: number;
  segmentType: string;
  isNight: boolean;
  isDeepNight: boolean;
  isSunday: boolean;
  isHoliday: boolean;
  isSpecialDay: boolean;
  baseWageEur: number;
  payableRatePercent: number;
  paidAmountEur: number;
  taxExemptPercent: number;
  taxExemptAmountEur: number;
  taxableAmountEur: number;
  socialInsuranceExemptAmountEur: number;
  calculationTrace: string;
};

export type TimesheetAllowanceBreakdown = {
  timesheetId: number;
  employeeId: number;
  employeeName: string;
  employeeCode: string;
  workDate: string;
  actualStartBerlin: string;
  actualEndBerlin: string;
  workedMinutes: number;
  baseWageEur: number;
  totalPaidAmountEur: number;
  totalTaxExemptAmountEur: number;
  totalTaxableAmountEur: number;
  totalSvExemptAmountEur: number;
  segments: SegmentCalculation[];
  calculationIssue: string | null;
  locked: boolean;
};

export type BranchAllowanceSummary = {
  branchId: string;
  fromDate: string;
  toDate: string;
  totalTimesheetsCount: number;
  totalPaidAllowancesEur: number;
  totalTaxExemptEur: number;
  totalTaxableEur: number;
  totalSvExemptEur: number;
  timesheets: TimesheetAllowanceBreakdown[];
};

// API calls for Leave (F06)
export const getLeaveTypes = () => api<LeaveType[]>("/leaves/types");

export const getLeaveBalances = (employeeId?: number, year?: number) => {
  const p = new URLSearchParams();
  if (employeeId) p.set("employeeId", String(employeeId));
  if (year) p.set("year", String(year));
  return api<LeaveBalance[]>(`/leaves/balances?${p.toString()}`);
};

export const getLeaveRequests = (employeeId?: number, status?: string) => {
  const p = new URLSearchParams();
  if (employeeId) p.set("employeeId", String(employeeId));
  if (status) p.set("statusFilter", status);
  return api<LeaveRequest[]>(`/leaves/requests?${p.toString()}`);
};

export const createLeaveRequest = (body: {
  employeeId?: number;
  leaveTypeId: number;
  startDate: string;
  endDate: string;
  dayFraction?: "FULL_DAY" | "HALF_DAY_AM" | "HALF_DAY_PM";
  reason: string;
}) => api<LeaveRequest>("/leaves/requests", "POST", body);

export const cancelLeaveRequest = (requestId: number, reason?: string) =>
  api<LeaveRequest>(`/leaves/requests/${requestId}/cancel`, "POST", { reason });

export const approveLeaveCancellation = (requestId: number, notes?: string) =>
  api<LeaveRequest>(`/leaves/requests/${requestId}/cancel/approve`, "POST", { notes });

export const rejectLeaveCancellation = (requestId: number, notes?: string) =>
  api<LeaveRequest>(`/leaves/requests/${requestId}/cancel/reject`, "POST", { notes });

export const approveLeaveRequest = (requestId: number, notes?: string) =>
  api<LeaveRequest>(`/leaves/requests/${requestId}/approve`, "POST", { notes });

export const rejectLeaveRequest = (requestId: number, notes?: string) =>
  api<LeaveRequest>(`/leaves/requests/${requestId}/reject`, "POST", { notes });

export const getSicknessAbsences = (employeeId?: number) => {
  const p = new URLSearchParams();
  if (employeeId) p.set("employeeId", String(employeeId));
  return api<SicknessAbsence[]>(`/leaves/sickness?${p.toString()}`);
};

export const recordSicknessAbsence = (body: {
  employeeId: number;
  startDate: string;
  endDate: string;
  documentRef?: string;
  hasMedicalCertificate: boolean;
  isChildSickLeave: boolean;
  certificateDate?: string;
}) => api<SicknessAbsence>("/leaves/sickness", "POST", body);

export const getCompensatoryRest = (employeeId?: number) => {
  const p = new URLSearchParams();
  if (employeeId) p.set("employeeId", String(employeeId));
  return api<CompensatoryRest[]>(`/leaves/compensatory-rests?${p.toString()}`);
};

export const completeCompensatoryRest = (restId: number, restDate: string) =>
  api<CompensatoryRest>(`/leaves/compensatory-rests/${restId}/fulfill`, "POST", { restDate });

// API calls for Allowance (F07)
export const getPublicHolidays = (branchId?: string, year?: number, stateCode?: string) => {
  const p = new URLSearchParams();
  if (stateCode) p.set("stateCode", stateCode);
  else if (branchId) p.set("branchId", String(branchId));
  if (year) p.set("year", String(year));
  return api<PublicHoliday[]>(`/allowances/holidays?${p.toString()}`);
};

export const calculateTimesheetAllowance = (timesheetId: number) =>
  api<TimesheetAllowanceBreakdown>(`/allowances/calculate/${timesheetId}`, "POST");

export const getTimesheetAllowance = (timesheetId: number) =>
  api<TimesheetAllowanceBreakdown>(`/allowances/timesheets/${timesheetId}`);

export const getBranchAllowanceSummary = (
  branchId: string,
  fromDate?: string,
  toDate?: string
) => {
  const p = new URLSearchParams();
  if (branchId) p.set("branchId", String(branchId));
  if (fromDate) p.set("fromDate", fromDate);
  if (toDate) p.set("toDate", toDate);
  return api<BranchAllowanceSummary>(`/allowances/branch-summary?${p.toString()}`);
};

export const addContractRevision = (
  employeeId: number,
  body: {
    contractNumber?: string;
    contractType: string;
    payType: string;
    startDate: string;
    endDate?: string | null;
    standardWeeklyMinutes: number;
    collectiveAgreementReference?: string;
  },
) => api<void>(`/workforce/employees/${employeeId}/contracts`, "POST", body);

export const deleteContract = (contractId: number) =>
  api<void>(`/workforce/contracts/${contractId}`, "DELETE");

export const addWageRevision = (
  contractId: number,
  body: {
    validFrom: string;
    validTo?: string | null;
    grossHourlyEur?: number | null;
    grossMonthlyEur?: number | null;
    sfnApprovedHourlyBaseEur?: number | null;
    currencyCode?: string;
  },
) => api<void>(`/workforce/contracts/${contractId}/wages`, "POST", body);

export const addWorkRestriction = (
  employeeId: number,
  body: {
    restrictionType: string;
    validFrom: string;
    validTo?: string | null;
    maxDailyMinutes?: number | null;
    maxWeeklyMinutes?: number | null;
    allowNightShift: boolean;
    allowSunday: boolean;
    schedulingRuleSummary: string;
    confidentialNotes?: string | null;
  },
) => api<void>(`/workforce/employees/${employeeId}/restrictions`, "POST", body);

export const getMyNotifications = () => api<NotificationItem[]>("/workforce/notifications");
export const getMyChangeRequests = () => api<AttendanceChangeRequest[]>("/reconciliation/my-change-requests");
export const resolveAttendanceException = (exceptionId: number, notes?: string) =>
  api<{ success: boolean; message: string }>(`/reconciliation/exceptions/${exceptionId}/resolve`, "POST", { notes });
export const createShiftTemplate = (body: {
  branchId: string;
  templateCode: string;
  templateName: string;
  localStartTime: string;
  localEndTime: string;
  endsNextDay: boolean;
  defaultBreakMinutes: number;
  requiredHeadcount?: number;
}) => api<ShiftTemplate>("/scheduling/templates", "POST", body);
export const approveLeaveBalance = (body: {
  employeeId: number;
  year: number;
  entitledDays: number;
  carriedDays: number;
}) => api<LeaveBalance>("/leaves/balances", "POST", body);

// F03 Gaps: Recurring, Edit/Cancel Published, Revisions & Open Shift Claims
export const createRecurringShifts = (body: {
  branchId: string;
  employeeId?: number | null;
  templateId: number;
  workLocationId?: string | null;
  startDate: string;
  endDate: string;
  daysOfWeek: number[];
  headcount?: number;
}) => api<Shift[]>("/scheduling/shifts/recurring", "POST", body);

export const updateShift = (shiftId: number, body: {
  start?: string;
  end?: string;
  breakMinutes?: number;
  workLocationId?: string;
  changeReason?: string;
}) => api<Shift>(`/scheduling/shifts/${shiftId}`, "PUT", body);

export const deleteShiftWithReason = (shiftId: number, reason?: string) =>
  api<void>(`/scheduling/shifts/${shiftId}${reason ? `?reason=${encodeURIComponent(reason)}` : ""}`, "DELETE");

export const listShiftRevisions = (branchId: string) =>
  api<ShiftRevision[]>(`/scheduling/revisions?branchId=${encodeURIComponent(branchId)}`);

export const listOpenShifts = (start: string, end: string, branchId?: string) => {
  const p = new URLSearchParams({ start, end });
  if (branchId) p.set("branchId", branchId);
  return api<Shift[]>(`/scheduling/open-shifts?${p.toString()}`);
};

export const claimOpenShift = (shiftId: number, note?: string) =>
  api<ShiftClaimRequest>(`/scheduling/open-shifts/${shiftId}/claim`, "POST", { note });

export const listClaimRequests = (branchId?: string) =>
  api<ShiftClaimRequest[]>(`/scheduling/claim-requests${branchId ? `?branchId=${encodeURIComponent(branchId)}` : ""}`);

export const approveClaimRequest = (claimId: number, reason?: string) =>
  api<ShiftClaimRequest>(`/scheduling/claim-requests/${claimId}/approve`, "POST", { reason });

export const rejectClaimRequest = (claimId: number, reason?: string) =>
  api<ShiftClaimRequest>(`/scheduling/claim-requests/${claimId}/reject`, "POST", { reason });

// F04 Gap: Missing Check-out Scan
export const scanMissingCheckouts = (branchId: string) =>
  api<{ success: boolean; flaggedCount: number }>(`/attendance/scan-missing-checkouts?branchId=${encodeURIComponent(branchId)}`, "POST");

// F07 & F14.01: Allowance Policies & Versioning
export type AllowanceRateConfig = {
  allowanceRateId?: number;
  allowanceCode: string;
  paymentPercent: number;
  stackingGroup?: string;
  stackingBehavior?: string;
};

export type AllowancePolicy = {
  policyId: number;
  legalEntityId: string;
  policyCode: string;
  validFrom: string;
  validTo: string | null;
  approvalStatus: string;
  approvedByUserId: string | null;
  referenceDocument: string;
  stackingMode: "ADDITIVE" | "PRIORITY_MAX";
  versionNumber: number;
  description: string | null;
  rates: AllowanceRateConfig[];
};

export const getAllowancePolicies = (legalEntityId?: string) =>
  api<AllowancePolicy[]>(`/allowances/policies${legalEntityId ? `?legalEntityId=${encodeURIComponent(legalEntityId)}` : ""}`);

export const saveAllowancePolicy = (body: {
  legalEntityId: string;
  policyCode: string;
  validFrom: string;
  validTo?: string | null;
  stackingMode: "ADDITIVE" | "PRIORITY_MAX";
  referenceDocument?: string;
  description?: string;
  rates: AllowanceRateConfig[];
}) => api<AllowancePolicy>("/allowances/policies", "POST", body);

// F08: Compliance Monitoring Types & API
export type ComplianceIncident = {
  incidentId: number;
  employeeId: number;
  employeeName: string;
  employeeCode: string;
  branchId: string;
  branchName: string;
  shiftId: number | null;
  timesheetId: number | null;
  sourcePhase: "PLANNED" | "ACTUAL";
  ruleCode: string;
  legalReference: string | null;
  ruleVersion: string;
  employeeGroup: "ADULT" | "YOUTH" | "MATERNITY" | "RESTRICTED" | "PROTECTED_GROUP";
  workDate: string | null;
  severity: "INFO" | "WARNING" | "BLOCKER";
  status: "OPEN" | "ACKNOWLEDGED" | "IN_REVIEW" | "RESOLVED_JUSTIFIED" | "REMEDIATED" | "ESCALATED_HR";
  detailsVi: string;
  detailsDe: string;
  justificationNotes: string | null;
  evidenceUrl: string | null;
  resolutionOutcome: string | null;
  requiresHrSignoff: boolean;
  resolvedByUserId: string | null;
  resolvedAtUtc: string | null;
  createdAtUtc: string;
};

export type ComplianceHistoryEntry = {
  historyId: number;
  incidentId: number;
  actionType: string;
  previousStatus: string | null;
  newStatus: string;
  actorUserId: string;
  actorRole: string | null;
  justificationNotes: string | null;
  evidenceUrl: string | null;
  createdAtUtc: string;
};

export type EmployeeComplianceMonitoring = {
  employeeId: number;
  employeeName: string;
  employeeCode: string;
  branchId: string;
  branchName: string;
  employeeGroup: string;
  avgWindowStart: string;
  avgWindowEnd: string;
  avgWindowMinutes: number;
  avgHoursPerWorkday: number;
  avgMaxAllowedMinutes: number;
  exceedsAverage8h: boolean;
  workedSundaysYear: number;
  freeSundaysRemaining: number;
  minRequiredFreeSundays: number;
  freeSundayRisk: boolean;
  openCompensatoryRestCount: number;
  overdueCompensatoryRestCount: number;
};

export type ComplianceRule = {
  complianceRuleId: number;
  ruleCode: string;
  validFrom: string;
  validTo: string | null;
  legalReference: string;
  reviewStatus: string;
  titleVi: string | null;
  titleDe: string | null;
  defaultSeverity: string;
  ruleVersion: string;
};

export type ComplianceDashboard = {
  kpis: {
    totalIncidents: number;
    openCount: number;
    inReviewCount: number;
    blockerCount: number;
    warningCount: number;
    resolvedCount: number;
    overdueRestCount: number;
    avgWindowBreaches: number;
    freeSundayAlerts: number;
  };
  incidents: ComplianceIncident[];
  employeeMonitoring: EmployeeComplianceMonitoring[];
  rules: ComplianceRule[];
  restaurantRestExceptionEnabled: boolean;
  minFreeSundaysPerYear: number;
};

export const getComplianceDashboard = (params: {
  branchId?: string;
  fromDate?: string;
  toDate?: string;
  severity?: string;
  sourcePhase?: string;
  employeeGroup?: string;
  status?: string;
}) => {
  const p = new URLSearchParams();
  if (params.branchId) p.set("branchId", params.branchId);
  if (params.fromDate) p.set("fromDate", params.fromDate);
  if (params.toDate) p.set("toDate", params.toDate);
  if (params.severity) p.set("severity", params.severity);
  if (params.sourcePhase) p.set("sourcePhase", params.sourcePhase);
  if (params.employeeGroup) p.set("employeeGroup", params.employeeGroup);
  if (params.status) p.set("status", params.status);
  return api<ComplianceDashboard>(`/compliance/dashboard?${p.toString()}`);
};

export const scanCompliance = (branchId?: string, fromDate?: string, toDate?: string) => {
  const p = new URLSearchParams();
  if (branchId) p.set("branchId", branchId);
  if (fromDate) p.set("fromDate", fromDate);
  if (toDate) p.set("toDate", toDate);
  return api<{ success: boolean; scannedBranches: number }>(`/compliance/scan?${p.toString()}`, "POST");
};

export const getComplianceIncidentHistory = (incidentId: number) =>
  api<ComplianceHistoryEntry[]>(`/compliance/incidents/${incidentId}/history`);

export const acknowledgeComplianceIncident = (incidentId: number, notes?: string) =>
  api<{ success: boolean; status: string }>(`/compliance/incidents/${incidentId}/acknowledge`, "POST", { notes });

export const justifyComplianceIncident = (incidentId: number, body: {
  justificationNotes: string;
  evidenceUrl?: string;
  outcome?: string;
  closeIncident: boolean;
}) => api<{ success: boolean; status: string }>(`/compliance/incidents/${incidentId}/justify`, "POST", body);

export const signOffComplianceIncident = (incidentId: number, body: {
  approve: boolean;
  notes?: string;
  outcome?: string;
}) => api<{ success: boolean; status: string }>(`/compliance/incidents/${incidentId}/signoff`, "POST", body);

export const getComplianceExportUrl = (params: {
  branchId?: string;
  fromDate?: string;
  toDate?: string;
  severity?: string;
  sourcePhase?: string;
  employeeGroup?: string;
  status?: string;
}) => {
  const p = new URLSearchParams();
  if (params.branchId) p.set("branchId", params.branchId);
  if (params.fromDate) p.set("fromDate", params.fromDate);
  if (params.toDate) p.set("toDate", params.toDate);
  if (params.severity) p.set("severity", params.severity);
  if (params.sourcePhase) p.set("sourcePhase", params.sourcePhase);
  if (params.employeeGroup) p.set("employeeGroup", params.employeeGroup);
  if (params.status) p.set("status", params.status);
  return `/api/v1/compliance/export?${p.toString()}`;
};

// Employee PWA: Face Biometrics (DSGVO Art. 9) & GPS Attendance API
export type FaceProfile = {
  employeeId: number;
  employeeName: string;
  employeeCode: string;
  branchId: string | null;
  branchName: string | null;
  status: "NOT_ENROLLED" | "PENDING_APPROVAL" | "ACTIVE" | "REJECTED" | "REVOKED";
  consentGranted: boolean;
  consentVersion: string | null;
  consentGrantedAtUtc: string | null;
  consentRevokedAtUtc: string | null;
  sampleCount: number;
  enrolledAtUtc: string | null;
  reviewedByUserId: string | null;
  reviewedAtUtc: string | null;
  reviewNotes: string | null;
};

export const getMyBiometricProfile = () => api<FaceProfile>("/attendance/biometrics/me");

export const updateBiometricConsent = (granted: boolean, consentVersion = "DSGVO_ART9_2026_V1") =>
  api<FaceProfile>("/attendance/biometrics/consent", "POST", { granted, consentVersion });

export const enrollFaceSamples = (samples: number[][], livenessVerified: boolean) =>
  api<FaceProfile>("/attendance/biometrics/enroll", "POST", { samples, livenessVerified });

export const eraseMyBiometrics = () => api<FaceProfile>("/attendance/biometrics/me", "DELETE");

export const listBiometricProfiles = (branchId?: string) =>
  api<FaceProfile[]>(`/attendance/biometrics/profiles${branchId ? `?branchId=${encodeURIComponent(branchId)}` : ""}`);

export const approveBiometricProfile = (employeeId: number, notes?: string) =>
  api<FaceProfile>(`/attendance/biometrics/profiles/${employeeId}/approve`, "POST", { notes });

export const rejectBiometricProfile = (employeeId: number, notes?: string) =>
  api<FaceProfile>(`/attendance/biometrics/profiles/${employeeId}/reject`, "POST", { notes });

export const revokeBiometricProfile = (employeeId: number, notes?: string) =>
  api<FaceProfile>(`/attendance/biometrics/profiles/${employeeId}/revoke`, "POST", { notes });



