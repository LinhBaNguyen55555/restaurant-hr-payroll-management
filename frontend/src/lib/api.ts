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
      ["Vi phạm quy định giờ làm", "Verstoß gegen gesetzliche Arbeitszeit- und Pausenvorschriften."],
      ["Không thể công bố lịch do có vi phạm bắt buộc về giờ làm", "Veröffentlichung wegen verbindlicher Arbeitszeitverstöße (Blocker) blockiert."],
      ["Không thể xếp lịch cho ngày đã qua theo giờ Đức", "Schichtplanung für vergangene Tage (Europe/Berlin) nicht zulässig."],
      ["Không thể tạo lịch ca lặp cho ngày đã qua theo giờ Đức", "Serienschichten für vergangene Tage (Europe/Berlin) nicht zulässig."],
      ["Không thể chuyển/sửa ca cho ngày đã qua theo giờ Đức", "Schichtänderung auf vergangene Tage (Europe/Berlin) nicht zulässig."],
      ["Không có ngày nào trong khoảng đã chọn khớp với thứ trong tuần", "Kein Tag im gewählten Zeitraum entspricht den ausgewählten Wochentagen."],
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
      ["Vui lòng đồng ý bật tùy chọn Face ID / Vân tay", "Bitte zuerst der optionalen Gerätebiometrie (Face ID / Fingerabdruck) zustimmen."],
      ["Bạn chưa bật tùy chọn Face ID / Vân tay", "Gerätebiometrie-Option (Face ID / Fingerabdruck) ist noch nicht aktiviert."],
      ["Bạn chưa đăng ký Face ID / Vân tay", "Noch kein Passkey (Face ID / Fingerabdruck) auf diesem Gerät registriert."],
      ["Khóa Face ID / Vân tay đã lưu thuộc tên miền khác", "Gespeicherter Passkey gehört zu einer anderen Domain. Bitte auf dieser URL neu registrieren."],
      ["Tùy chọn Face ID / Vân tay chưa được kích hoạt", "Gerätebiometrie-Option ist für dieses Konto nicht aktiviert."],
      ["Dữ liệu đăng ký khóa thiết bị chưa đầy đủ", "Passkey-Registrierungsdaten sind unvollständig."],
      ["Dữ liệu xác thực Face ID / Vân tay chưa đầy đủ", "Passkey-Verifizierungsdaten sind unvollständig."],
      ["Phiên xác thực Face ID / Vân tay đã hết hạn", "Passkey-Sitzung abgelaufen. Bitte erneut versuchen."],
      ["Thử thách xác thực Face ID / Vân tay đã được sử dụng", "Passkey-Challenge wurde bereits verwendet. Bitte neu starten."],
      ["Phiên xác thực Face ID / Vân tay không hợp lệ", "Ungültige Passkey-Sitzung."],
      ["Thiết bị chưa hoàn tất xác thực Face ID / Vân tay", "Benutzerverifizierung (Face ID / Fingerabdruck) auf dem Gerät fehlt."],
      ["Chữ ký Face ID / Vân tay không hợp lệ", "Ungültige Passkey-Signatur."],
      ["Trình duyệt không hỗ trợ khóa sinh trắc học thiết bị qua địa chỉ IP", "WebAuthn wird über IP-Adressen nicht unterstützt. Bitte localhost oder HTTPS verwenden."],
      ["Khóa thiết bị này đã được gắn với một nhân viên khác", "Dieser Passkey ist bereits einem anderen Mitarbeitenden zugeordnet."],
      ["Không tìm thấy khóa thiết bị cần xóa", "Der zu löschende Passkey wurde nicht gefunden."],
      ["Đã có mức lương hiệu lực từ ngày", "Für dieses Datum oder später besteht bereits eine Entgeltstufe. Bitte neueres Datum wählen oder vorhandene Stufe bearbeiten/löschen."],
      ["Khoảng hiệu lực", "Der Gültigkeitszeitraum überschneidet sich mit einer bestehenden Entgeltstufe."],
      ["Không tìm thấy mức lương", "Entgeltstufe nicht gefunden."],
      ["Không thể xóa mức lương này vì đã phát sinh dữ liệu", "Diese Entgeltstufe kann nicht gelöscht werden, da bereits Zuschlagsberechnungen vorliegen."],
      ["Không thể xóa hợp đồng này vì đã có dữ liệu", "Dieser Vertrag kann nicht gelöscht werden, da bereits Zuschlagsberechnungen vorliegen."],
      ["Ngày áp dụng mức lương", "Das Gültigkeitsdatum der Entgeltstufe liegt außerhalb des Vertragszeitraums."],
      ["Ngày kết thúc không được nhỏ hơn ngày áp dụng", "Enddatum darf nicht vor dem Startdatum liegen."],
      ["Không thể xóa hoặc thay đổi vì dữ liệu này đang được tham chiếu", "Datensatz kann nicht gelöscht oder geändert werden, da noch verknüpfte Einträge bestehen."],
      ["Không thể đổi hình thức trả lương vì hợp đồng đã có bậc lương", "Die Entgeltart kann nicht geändert werden, solange Entgeltstufen vorhanden sind."],
      ["Khoảng ngày hợp đồng phải bao phủ ngày bắt đầu của các mức lương", "Der Vertragszeitraum muss bestehende Entgeltstufen abdecken."],
      ["Khoảng hiệu lực hợp đồng bị chồng chéo", "Der Vertragszeitraum überschneidet sich mit einem anderen Vertrag."],
      ["Không thể xóa hồ sơ nhân viên này vì đã phát sinh dữ liệu", "Mitarbeitendenprofil kann nicht gelöscht werden, da bereits Bewegungsdaten vorliegen."],
      ["Không thể sửa hoặc xóa hồ sơ nghỉ ốm thuộc kỳ lương đã duyệt/khóa", "Krankmeldung in einem freigegebenen oder gesperrten Entgeltzeitraum kann nicht geändert oder gelöscht werden."],
      ["Không tìm thấy mẫu ca cần", "Schichtvorlage nicht gefunden."],
      ["Không tìm thấy hồ sơ nghỉ ốm cần", "Krankmeldung nicht gefunden."],
      ["Không thể xóa loại thu nhập này vì đã được gán", "Vergütungsart wird bereits verwendet und kann nicht gelöscht werden."],
      ["Không thể xóa trung tâm chi phí này vì đã có dữ liệu", "Kostenstelle wird bereits in Entgeltabrechnungen verwendet und kann nicht gelöscht werden."],
      ["Không thể xóa quỹ bảo hiểm y tế này vì đang có hồ sơ", "Krankenkasse wird in SV-Profilen verwendet und kann nicht gelöscht werden."],
      ["Không tìm thấy loại thu nhập", "Vergütungsart nicht gefunden."],
      ["Không tìm thấy trung tâm chi phí", "Kostenstelle nicht gefunden."],
      ["Không tìm thấy quỹ bảo hiểm y tế", "Krankenkasse nicht gefunden."],
      ["Ca đề nghị đổi không thể trùng với ca trống", "Die angebotene Schicht darf nicht mit der offenen Schicht identisch sein."],
      ["Không tìm thấy ca làm việc bạn muốn đổi", "Die angebotene Schicht wurde nicht gefunden."],
      ["Bạn chỉ có thể đề nghị đổi ca làm việc của chính mình", "Es können nur eigene Schichten zum Tausch angeboten werden."],
      ["Chỉ có thể đề nghị đổi các ca đã được công bố", "Nur veröffentlichte Schichten können zum Tausch angeboten werden."],
      ["Không thể đổi ca đã bắt đầu hoặc đã qua", "Eine bereits begonnene oder vergangene Schicht kann nicht getauscht werden."],
      ["Ca này đang nằm trong một yêu cầu đổi hoặc nhận ca khác", "Für diese Schicht liegt bereits ein anderer offener Antrag vor."],
      ["Ca nhân viên đề nghị đổi không còn hợp lệ", "Die angebotene Schicht ist nicht mehr gültig oder wurde geändert."],
      ["Không tìm thấy điều kiện bảo vệ", "Schutzbedingung nicht gefunden."],
      ["Vui lòng nhập ngày nghỉ việc khi chuyển trạng thái sang Nghỉ việc", "Bitte Austrittsdatum angeben, wenn der Status auf Ausgetreten gesetzt wird."],
      ["Ngày tuyển dụng mới", "Das neue Eintrittsdatum liegt nach einem bestehenden Vertragsbeginn."],
      ["Trạng thái hợp đồng không hợp lệ", "Ungültiger Vertragsstatus."],
      ["Trạng thái làm việc không hợp lệ", "Ungültiger Beschäftigungsstatus."],
      ["Email đã thuộc một hồ sơ nhân viên khác", "Die E-Mail-Adresse gehört bereits zu einem anderen Mitarbeitendenprofil."],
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
    ["Bitte zuerst einen Authenticator einrichten", "Vui lòng thiết lập ứng dụng xác thực (MFA) trước."],
    ["Einrichtung abgelaufen", "Phiên thiết lập đã hết hạn. Vui lòng thực hiện lại."],
    ["Der Code ist ungültig oder bereits verwendet", "Mã xác thực không đúng hoặc đã được sử dụng. Vui lòng thử mã kế tiếp."],
    ["Das Konto ist deaktiviert", "Tài khoản đã ngừng hoạt động. Vui lòng liên hệ quản trị viên."],
    ["Der Code oder die E-Mail existiert bereits", "Mã hoặc email đã tồn tại, hoặc dữ liệu vừa bị thay đổi. Vui lòng tải lại trang."],
    ["Die Eingaben sind unvollständig oder ungültig", "Dữ liệu nhập chưa đầy đủ hoặc không hợp lệ."],
    ["Ungültiges Jahr", "Năm không hợp lệ."],
    ["Ungültiges Bundesland", "Vùng bang không hợp lệ."],
    ["Ungültiger Zeitraum", "Khoảng thời gian không hợp lệ."],
    ["Anfrage nicht möglich", "Không thể thực hiện yêu cầu."],
    ["Rechtseinheit ist erforderlich", "Vui lòng chọn pháp nhân."],
    ["Abrechnungsperiode existiert bereits", "Kỳ lương này đã tồn tại."],
    ["Abrechnungsperiode nicht gefunden", "Không tìm thấy kỳ tính lương."],
    ["Abrechnungsperiode ist erforderlich", "Vui lòng chọn kỳ tính lương."],
    ["Periodenende darf nicht vor Periodenbeginn liegen", "Ngày kết thúc kỳ lương không được trước ngày bắt đầu."],
    ["Abgeschlossene Periode erlaubt nur Nachberechnungsläufe", "Kỳ lương đã chốt chỉ cho phép chạy truy lĩnh / tính lại lịch sử."],
    ["Ungültiger Lauf-Typ", "Loại đợt chạy lương không hợp lệ."],
    ["Entgeltlauf ist erforderlich", "Vui lòng chọn đợt chạy bảng lương."],
    ["Entgeltlauf nicht gefunden", "Không tìm thấy đợt chạy lương."],
    ["Ungültige steuerliche Behandlung", "Chế độ xử lý thuế thu nhập không hợp lệ."],
    ["Ungültige SV-Behandlung", "Chế độ xử lý bảo hiểm xã hội không hợp lệ."],
    ["Entgeltlauf ist bereits gesperrt", "Đợt chạy lương này đã được chốt khóa."],
    ["Brutto-Entgeltlauf wurde noch nicht berechnet", "Chưa chạy tính tổng thu nhập gộp cho kỳ này."],
    ["Steuerberechnung nach PAP liegt für diesen Entgeltlauf noch nicht vor", "Chưa chạy tính thuế PAP cho đợt lương này."],
    ["Entgeltlauf kann nicht gesperrt werden", "Không thể chốt khóa kỳ lương: vẫn còn cảnh báo chặn hoặc thiếu dữ liệu thuế cần xử lý."],
    ["Vergütungscode existiert bereits", "Mã khoản thu nhập này đã tồn tại."],
    ["Vergütungscode ist erforderlich", "Vui lòng nhập mã khoản thu nhập."],
    ["Bezeichnung ist erforderlich", "Vui lòng nhập tên khoản thu nhập / trung tâm chi phí."],
    ["Vergütungsart gehört zu einer anderen Rechtseinheit", "Loại thu nhập không thuộc cùng pháp nhân với nhân viên."],
    ["Betrag muss größer als 0 sein", "Số tiền phải lớn hơn 0 EUR."],
    ["Gültigkeitsdatum ist erforderlich", "Vui lòng chọn ngày bắt đầu hiệu lực."],
    ["Enddatum darf nicht vor Startdatum liegen", "Ngày kết thúc không được trước ngày bắt đầu."],
    ["Ungültiger Prüfstatus", "Trạng thái rà soát không hợp lệ."],
    ["Mindestlohnprüfung nicht gefunden", "Không tìm thấy bản ghi kiểm tra lương tối thiểu."],
    ["Kostenstellencode existiert bereits", "Mã trung tâm chi phí đã tồn tại."],
    ["Kostenstellencode ist erforderlich", "Vui lòng nhập mã trung tâm chi phí."],
    ["Mitarbeitender und Vergütungsart sind erforderlich", "Vui lòng chọn nhân viên và loại thu nhập."],
    ["Mitarbeitender ist erforderlich", "Vui lòng chọn nhân viên."],
    ["Mitarbeitender nicht gefunden", "Không tìm thấy nhân viên."],
    ["Steuerklasse muss zwischen 1 und 6 liegen", "Bậc thuế Đức phải nằm trong khoảng từ bậc 1 đến bậc 6."],
    ["Steuer-ID muss aus genau 11 Ziffern bestehen", "Mã số thuế cá nhân Đức (Steuer-ID) phải gồm đúng 11 chữ số."],
    ["ELStAM-Live-Synchronisation ist nicht aktiviert", "Kết nối ELStAM trực tuyến chưa được kích hoạt phép truy cập. Vui lòng dùng chế độ mô phỏng ELStAM hoặc nhập thủ công."],
    ["Gesperrter Lauf kann nur als historische Nachberechnung", "Kỳ lương đã chốt chỉ được phép chạy tính lại thuế lịch sử."],
    ["Pflichtdaten-Blocker", "Cảnh báo thiếu dữ liệu thuế bắt buộc (như thiếu bậc thuế) không thể bỏ qua — vui lòng cập nhật hồ sơ thuế trước."],
    ["Bitte geben Sie eine Begründung mit mindestens 10 Zeichen an", "Vui lòng nhập lý do xác nhận hợp lệ dài tối thiểu 10 ký tự."],
    ["Validierung nicht gefunden", "Không tìm thấy mục kiểm tra dữ liệu thuế."],
    ["Steuerberechnung nicht gefunden", "Không tìm thấy kết quả tính thuế."],
    ["Krankenkassen-Code ist erforderlich", "Vui lòng nhập mã quỹ bảo hiểm y tế."],
    ["Name der Krankenkasse ist erforderlich", "Vui lòng nhập tên quỹ bảo hiểm y tế."],
    ["Krankenkasse existiert bereits", "Mã quỹ bảo hiểm này đã tồn tại."],
    ["Regelwerkscode und Version sind erforderlich", "Vui lòng nhập mã quy tắc và phiên bản áp dụng."],
    ["Gültigkeitsjahr und Startdatum sind erforderlich", "Vui lòng chọn năm áp dụng và ngày bắt đầu hiệu lực."],
    ["Diese SV-Regelversion existiert bereits", "Phiên bản quy tắc bảo hiểm này đã tồn tại."],
    ["Beitragssatz muss zwischen 0 und 1 liegen", "Tỷ lệ đóng bảo hiểm dạng thập phân phải nằm trong khoảng 0 đến 1 (ví dụ 0.1460 cho 14,60%)."],
    ["Kinderanzahl muss zwischen 0 und 20 liegen", "Số con hợp lệ phải từ 0 đến 20."],
    ["Rechtsgrundlage oder Begründung für die SV-Einstufung ist erforderlich", "Vui lòng nhập căn cứ phân loại đối tượng bảo hiểm xã hội (tối thiểu 3 ký tự)."],
    ["Ungültige SV-Kategorie", "Nhóm đối tượng bảo hiểm xã hội không hợp lệ."],
    ["Abzugscode ist erforderlich", "Vui lòng nhập mã khoản khấu trừ."],
    ["Abzüge erfordern eine nachvollziehbare Rechtsgrundlage", "Khoản khấu trừ bắt buộc phải có căn cứ pháp lý hoặc thỏa thuận hợp lệ (tối thiểu 5 ký tự)."],
    ["Maximaler Netto-Anteil muss zwischen 0 und 100 Prozent liegen", "Tỷ lệ giới hạn tối đa trên lương ròng phải nằm trong khoảng 0–100%."],
    ["Abzug nicht gefunden", "Không tìm thấy khoản khấu trừ."],
    ["Abzug ohne dokumentierte Rechtsgrundlage kann nicht genehmigt werden", "Không thể duyệt khoản khấu trừ chưa có căn cứ rõ ràng."],
    ["Bitte eine Ablehnungsbegründung angeben", "Vui lòng nhập lý do từ chối khoản khấu trừ (tối thiểu 5 ký tự)."],
    ["Entgeltnachweis nicht gefunden", "Không tìm thấy phiếu lương điện tử."],
    ["Nur aktuell gültige Entgeltnachweise", "Chỉ có thể hủy hoặc phát hành bản thay thế đối với phiếu lương đang phát hành."],
    ["Ungültiger Korrekturtyp", "Loại điều chỉnh phiếu lương không hợp lệ."],
    ["Zugehöriges Abrechnungsergebnis nicht gefunden", "Không tìm thấy dữ liệu kết quả tính lương gốc."],
    ["Mindestlohn für Einstellungsdatum nicht konfiguriert", "Chưa cấu hình mức lương tối thiểu cho ngày tuyển dụng đã chọn."],
    ["Minijob-Grenze für Einstellungsdatum nicht konfiguriert", "Chưa cấu hình trần thu nhập Minijob cho ngày tuyển dụng đã chọn."],
    ["Mitarbeiter ist für sich überschneidende Schichten eingeteilt", "Nhân viên bị phân công 2 ca trùng giờ làm việc."],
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

export const dateTimeDE = (s: string | null | undefined, lang: "vi" | "de" = "de") =>
  s
    ? new Intl.DateTimeFormat(lang === "vi" ? "vi-VN" : "de-DE", {
        timeZone: "Europe/Berlin",
        day: "2-digit",
        month: "2-digit",
        year: "numeric",
        hour: "2-digit",
        minute: "2-digit",
        hourCycle: "h23",
      }).format(new Date(s))
    : "—";

export const AUDIT_TEXT_VI: Record<string, string> = {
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
  offeredShiftId: number | null;
  offeredWorkLocationName: string | null;
  offeredStartUtc: string | null;
  offeredEndUtc: string | null;
  offeredBreakMinutes: number | null;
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

export type EmployeeBusySchedule = {
  busyId: number;
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  branchNames: string;
  scheduleKind: "ONE_TIME" | "RECURRING_WEEKDAY";
  startDate: string;
  endDate: string | null;
  dayOfWeek: number | null;
  isAllDay: boolean;
  localStartTime: string | null;
  localEndTime: string | null;
  priorityLevel: "HARD" | "PREFERRED";
  reason: string;
  status: "ACTIVE" | "CANCELLED";
  reviewStatus: "PENDING_REVIEW" | "ACKNOWLEDGED" | "DECLINED";
  reviewedByUserId: string | null;
  reviewNote: string | null;
  reviewedAtUtc: string | null;
  createdAtUtc: string;
  updatedAtUtc: string;
};

export type BusyConflictDetail = {
  busyId: number;
  priorityLevel: "HARD" | "PREFERRED";
  scheduleKind: "ONE_TIME" | "RECURRING_WEEKDAY";
  reviewStatus: "PENDING_REVIEW" | "ACKNOWLEDGED" | "DECLINED";
  conflictDate: string;
  busyStartTime: string | null;
  busyEndTime: string | null;
  isAllDay: boolean;
  reason: string;
};

export type EmployeeAvailabilityItem = {
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  positionName: string;
  availabilityStatus: "AVAILABLE" | "BUSY_PREFERRED" | "BUSY_HARD" | "SHIFT_CONFLICT" | "LEAVE_OR_SICK";
  scheduledMinutesInWeek: number;
  busyConflicts: BusyConflictDetail[];
  lawIssuesVi: string[];
  lawIssuesDe: string[];
  summaryVi: string;
  summaryDe: string;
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

export const updateSicknessAbsence = (
  absenceId: number,
  body: {
    employeeId?: number;
    startDate: string;
    endDate: string;
    documentRef?: string;
    hasMedicalCertificate: boolean;
    isChildSickLeave: boolean;
    certificateDate?: string;
  },
) => api<SicknessAbsence>(`/leaves/sickness/${absenceId}`, "PUT", body);

export const deleteSicknessAbsence = (absenceId: number) =>
  api<void>(`/leaves/sickness/${absenceId}`, "DELETE");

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

export const updateEmployee = (
  employeeId: number,
  body: {
    firstName: string;
    lastName: string;
    dateOfBirth?: string | null;
    email?: string | null;
    hireDate: string;
    terminationDate?: string | null;
    employmentStatus: string;
    positionId?: number | null;
  },
) => api<void>(`/workforce/employees/${employeeId}`, "PUT", body);

export const deleteEmployee = (employeeId: number) =>
  api<void>(`/workforce/employees/${employeeId}`, "DELETE");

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

export const updateContract = (
  contractId: number,
  body: {
    contractType: string;
    payType: string;
    startDate: string;
    endDate?: string | null;
    standardWeeklyMinutes: number;
    collectiveAgreementReference?: string | null;
    status?: string;
  },
) => api<void>(`/workforce/contracts/${contractId}`, "PUT", body);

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

export const updateWageRate = (
  wageRateId: number,
  body: {
    validFrom: string;
    validTo?: string | null;
    grossHourlyEur?: number | null;
    grossMonthlyEur?: number | null;
    sfnApprovedHourlyBaseEur?: number | null;
    currencyCode?: string;
  },
) => api<void>(`/workforce/wages/${wageRateId}`, "PUT", body);

export const deleteWageRate = (wageRateId: number) =>
  api<void>(`/workforce/wages/${wageRateId}`, "DELETE");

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

export const updateWorkRestriction = (
  restrictionId: number,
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
) => api<void>(`/workforce/restrictions/${restrictionId}`, "PUT", body);

export const deleteWorkRestriction = (restrictionId: number) =>
  api<void>(`/workforce/restrictions/${restrictionId}`, "DELETE");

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

export const updateShiftTemplate = (
  templateId: number,
  body: {
    templateCode: string;
    templateName: string;
    localStartTime: string;
    localEndTime: string;
    endsNextDay: boolean;
    defaultBreakMinutes: number;
    requiredHeadcount?: number;
  },
) => api<ShiftTemplate>(`/scheduling/templates/${templateId}`, "PUT", body);

export const deleteShiftTemplate = (templateId: number) =>
  api<void>(`/scheduling/templates/${templateId}`, "DELETE");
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

export const claimOpenShift = (shiftId: number, note?: string, offeredShiftId?: number | null) =>
  api<ShiftClaimRequest>(`/scheduling/open-shifts/${shiftId}/claim`, "POST", {
    note,
    offeredShiftId: offeredShiftId || null,
  });

export const listClaimRequests = (branchId?: string) =>
  api<ShiftClaimRequest[]>(`/scheduling/claim-requests${branchId ? `?branchId=${encodeURIComponent(branchId)}` : ""}`);

export const approveClaimRequest = (claimId: number, reason?: string) =>
  api<ShiftClaimRequest>(`/scheduling/claim-requests/${claimId}/approve`, "POST", { reason });

export const rejectClaimRequest = (claimId: number, reason?: string) =>
  api<ShiftClaimRequest>(`/scheduling/claim-requests/${claimId}/reject`, "POST", { reason });

// Busy Schedule / Unavailability Registration & Shift Planning Optimization
export const listMyBusySchedules = (params?: {
  employeeId?: number;
  from?: string;
  to?: string;
  includeCancelled?: boolean;
}) => {
  const p = new URLSearchParams();
  if (params?.employeeId != null) p.set("employeeId", String(params.employeeId));
  if (params?.from) p.set("from", params.from);
  if (params?.to) p.set("to", params.to);
  if (params?.includeCancelled) p.set("includeCancelled", "true");
  const qs = p.toString();
  return api<EmployeeBusySchedule[]>(`/scheduling/busy-schedules/my${qs ? `?${qs}` : ""}`);
};

export const createBusySchedule = (body: {
  employeeId?: number | null;
  scheduleKind: "ONE_TIME" | "RECURRING_WEEKDAY";
  startDate: string;
  endDate?: string | null;
  dayOfWeek?: number | null;
  isAllDay: boolean;
  localStartTime?: string | null;
  localEndTime?: string | null;
  priorityLevel: "HARD" | "PREFERRED";
  reason: string;
}) => api<EmployeeBusySchedule>("/scheduling/busy-schedules", "POST", body);

export const updateBusySchedule = (
  busyId: number,
  body: {
    employeeId?: number | null;
    scheduleKind: "ONE_TIME" | "RECURRING_WEEKDAY";
    startDate: string;
    endDate?: string | null;
    dayOfWeek?: number | null;
    isAllDay: boolean;
    localStartTime?: string | null;
    localEndTime?: string | null;
    priorityLevel: "HARD" | "PREFERRED";
    reason: string;
  },
) => api<EmployeeBusySchedule>(`/scheduling/busy-schedules/${busyId}`, "PUT", body);

export const cancelBusySchedule = (busyId: number) =>
  api<void>(`/scheduling/busy-schedules/${busyId}`, "DELETE");

export const listBranchBusySchedules = (params: {
  branchId: string;
  from?: string;
  to?: string;
  employeeId?: number | null;
  priorityLevel?: string;
  reviewStatus?: string;
  includeCancelled?: boolean;
}) => {
  const p = new URLSearchParams({ branchId: params.branchId });
  if (params.from) p.set("from", params.from);
  if (params.to) p.set("to", params.to);
  if (params.employeeId != null) p.set("employeeId", String(params.employeeId));
  if (params.priorityLevel) p.set("priorityLevel", params.priorityLevel);
  if (params.reviewStatus) p.set("reviewStatus", params.reviewStatus);
  if (params.includeCancelled) p.set("includeCancelled", "true");
  return api<EmployeeBusySchedule[]>(`/scheduling/busy-schedules/branch?${p.toString()}`);
};

export const reviewBusySchedule = (
  busyId: number,
  decision: "ACKNOWLEDGED" | "DECLINED",
  reviewNote?: string,
) =>
  api<EmployeeBusySchedule>(`/scheduling/busy-schedules/${busyId}/review`, "POST", {
    decision,
    reviewNote: reviewNote?.trim() || null,
  });

export const checkEmployeeAvailability = (
  branchId: string,
  start: string,
  end: string,
  excludeShiftId?: number | null,
) => {
  const p = new URLSearchParams({ branchId, start, end });
  if (excludeShiftId != null) p.set("excludeShiftId", String(excludeShiftId));
  return api<EmployeeAvailabilityItem[]>(`/scheduling/busy-schedules/availability?${p.toString()}`);
};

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

// Optional Device Passkey (Face ID / Touch ID / Fingerprint via WebAuthn opt-in)
export type PasskeyCredentialSummary = {
  id: number;
  credentialId: string;
  rpId: string;
  deviceLabel: string | null;
  createdAtUtc: string;
  lastUsedAtUtc: string | null;
};

export type PasskeyStatus = {
  employeeId: number;
  optInConsentGranted: boolean;
  consentVersion: string | null;
  consentGrantedAtUtc: string | null;
  consentRevokedAtUtc: string | null;
  credentialCount: number;
  currentDomainCredentialCount: number;
  currentRpId: string | null;
  rpIdCompatible: boolean;
  activeCredentials: PasskeyCredentialSummary[];
};

export type PasskeyCreationOptions = {
  challengeId: string;
  challenge: string;
  rpId: string;
  rpName: string;
  origin: string;
  user: { id: string; name: string; displayName: string };
  excludeCredentials: Array<{ id: string; type: "public-key"; transports?: string[] }>;
  timeoutMs: number;
};

export type PasskeyRegisterVerifyPayload = {
  challengeId: string;
  credentialId: string;
  clientDataJson: string;
  attestationObject: string;
  publicKeySpkiBase64?: string;
  publicKeyAlgorithm?: number;
  deviceLabel?: string;
  transports?: string[];
};

export type PasskeyAssertionOptions = {
  challengeId: string;
  challenge: string;
  rpId: string;
  origin: string;
  allowCredentials: Array<{ id: string; type: "public-key"; transports?: string[] }>;
  userVerification: "required" | string;
  timeoutMs: number;
};

export type PasskeyAssertionPayload = {
  challengeId: string;
  credentialId: string;
  clientDataJson: string;
  authenticatorData: string;
  signature: string;
};

export const getMyPasskeyStatus = () => api<PasskeyStatus>("/attendance/biometrics/passkey/status");

export const updatePasskeyConsent = (granted: boolean, consentVersion = "WEBAUTHN_DEVICE_OPTIN_2026_V1") =>
  api<PasskeyStatus>("/attendance/biometrics/passkey/consent", "POST", { granted, consentVersion });

export const getPasskeyRegistrationOptions = () =>
  api<PasskeyCreationOptions>("/attendance/biometrics/passkey/register/options", "POST");

export const verifyPasskeyRegistration = (body: PasskeyRegisterVerifyPayload) =>
  api<PasskeyStatus>("/attendance/biometrics/passkey/register/verify", "POST", body);

export const getPasskeyAssertionOptions = () =>
  api<PasskeyAssertionOptions>("/attendance/biometrics/passkey/assert/options", "POST");

export const deleteMyPasskey = (passkeyId: number) =>
  api<PasskeyStatus>(`/attendance/biometrics/passkey/${passkeyId}`, "DELETE");

export const eraseMyPasskeys = () => api<PasskeyStatus>("/attendance/biometrics/passkey", "DELETE");

// Gross Payroll & German Payroll Tax API
export type PayrollPeriod = {
  periodId: number;
  legalEntityId: string;
  legalEntityName: string;
  periodCode: string;
  periodStart: string;
  periodEnd: string;
  paymentDueDate: string | null;
  status: "OPEN" | "PLANNED" | "LOCKED";
};

export type PayrollRun = {
  payrollRunId: number;
  periodId: number;
  periodCode: string;
  legalEntityId: string;
  legalEntityName: string;
  runNumber: number;
  runType: "REGULAR" | "RETRO";
  status: "DRAFT" | "GROSS_CALCULATED" | "TAX_CALCULATED" | "LOCKED";
  totalGrossEur: number;
  notes: string | null;
  createdByUserId: string;
  createdAtUtc: string;
  lockedAtUtc: string | null;
  employeeCount: number;
  minWageWarningCount: number;
  openBlockerCount: number;
};

export type PayrollItem = {
  itemId: number;
  resultId: number;
  employeeId: number;
  itemCode: string;
  itemType: string;
  description: string;
  quantity: number;
  rateEur: number;
  amountEur: number;
  incomeTaxTreatment: "TAXABLE" | "TAX_EXEMPT" | "FLAT_TAX" | "REVIEW_REQUIRED";
  socialInsuranceTreatment: "SV_SUBJECT" | "SV_EXEMPT" | "REVIEW_REQUIRED";
  sourceReference: string | null;
  branchId: string | null;
  branchName: string | null;
  costCenterId: number | null;
  costCenterCode: string | null;
  taxExemptAmountEur: number;
  svExemptAmountEur: number;
};

export type PayrollEmployeeResult = {
  resultId: number;
  payrollRunId: number;
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  contractType: string;
  payType: string;
  grossPayEur: number;
  basePayEur: number;
  paidAbsenceEur: number;
  allowancesEur: number;
  otherEarningsEur: number;
  incomeTaxEur: number;
  netPayEur: number;
  resultStatus: string;
  items: PayrollItem[];
};

export type AbsencePayCalculation = {
  calcId: number;
  payrollRunId: number;
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  sourceType: "LEAVE" | "SICKNESS" | "PUBLIC_HOLIDAY";
  sourceRefId: number | null;
  absenceDate: string;
  paidMinutes: number;
  hourlyRateEur: number;
  grossAmountEur: number;
  dedupReason: string | null;
  status: string;
};

export type MinimumWageCheck = {
  checkId: number;
  payrollRunId: number;
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  periodCode: string;
  statutoryMinWageEur: number;
  effectiveHourlyRateEur: number;
  qualifyingGrossEur: number;
  totalHours: number;
  shortfallEur: number;
  severity: "OK" | "WARNING" | "RISK";
  reviewStatus: "OK" | "PENDING_REVIEW" | "RESOLVED" | "ACKNOWLEDGED";
  resolutionNotes: string | null;
  reviewedByUserId: string | null;
  reviewedAtUtc: string | null;
};

export type CostCenterSummary = {
  costCenterId: number | null;
  costCenterCode: string;
  costCenterName: string;
  legalEntityId: string;
  legalEntityName: string;
  branchId: string;
  branchName: string;
  employeeCount: number;
  workedHours: number;
  baseGrossEur: number;
  absencePayEur: number;
  allowancesEur: number;
  otherEarningsEur: number;
  totalGrossEur: number;
};

export type CostAllocationRow = {
  allocationId: number;
  payrollRunId: number;
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  costCenterId: number | null;
  costCenterCode: string;
  costCenterName: string;
  legalEntityId: string;
  legalEntityName: string;
  actualBranchId: string;
  actualBranchName: string;
  workedHours: number;
  baseGrossEur: number;
  absencePayEur: number;
  allowancesEur: number;
  otherEarningsEur: number;
  totalGrossEur: number;
};

export type ReconciliationReport = {
  payrollRunId: number;
  periodCode: string;
  legalEntityId: string;
  legalEntityName: string;
  employeeResultsTotalGrossEur: number;
  allocatedTotalGrossEur: number;
  varianceEur: number;
  balanced: boolean;
  costCenterSummaries: CostCenterSummary[];
  rows: CostAllocationRow[];
};

export type EarningType = {
  earningTypeId: number;
  legalEntityId: string;
  code: string;
  nameVi: string;
  nameDe: string;
  frequency: "RECURRING" | "ONE_TIME";
  defaultAmountEur: number;
  incomeTaxTreatment: "TAXABLE" | "TAX_EXEMPT" | "FLAT_TAX" | "REVIEW_REQUIRED";
  socialInsuranceTreatment: "SV_SUBJECT" | "SV_EXEMPT" | "REVIEW_REQUIRED";
  countsForMinWage: boolean;
  active: boolean;
};

export type EmployeeEarning = {
  employeeEarningId: number;
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  earningTypeId: number;
  earningCode: string;
  earningNameVi: string;
  earningNameDe: string;
  frequency: "RECURRING" | "ONE_TIME";
  incomeTaxTreatment: string;
  socialInsuranceTreatment: string;
  amountEur: number;
  validFrom: string;
  validTo: string | null;
  targetPeriodId: number | null;
  branchId: string | null;
  notes: string | null;
  status: "ACTIVE" | "CANCELLED";
};

export type CostCenter = {
  costCenterId: number;
  legalEntityId: string;
  branchId: string | null;
  code: string;
  nameVi: string;
  nameDe: string;
  departmentCode: string | null;
  active: boolean;
};

export type PayrollEmployeeOption = {
  employeeId: number;
  employeeCode: string;
  displayName: string;
  legalEntityId: string;
  contractType: string;
  payType: string;
};

export type PayrollOverview = {
  periods: PayrollPeriod[];
  runs: PayrollRun[];
  earningTypes: EarningType[];
  employeeEarnings: EmployeeEarning[];
  costCenters: CostCenter[];
  employees: PayrollEmployeeOption[];
};

export type PayrollRunDetail = {
  run: PayrollRun;
  period: PayrollPeriod;
  employeeResults: PayrollEmployeeResult[];
  absencePayCalculations: AbsencePayCalculation[];
  minimumWageChecks: MinimumWageCheck[];
  reconciliation: ReconciliationReport;
};

export type MyPayslipRow = {
  payrollRunId: number;
  periodCode: string;
  periodStart: string;
  periodEnd: string;
  runStatus: string;
  grossPayEur: number;
  incomeTaxEur: number;
  netPayEur: number;
  resultStatus: string;
  items: PayrollItem[];
};

export type EmployeeTaxProfile = {
  taxProfileId: number;
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  legalEntityId: string | null;
  validFrom: string;
  validTo: string | null;
  taxClass: number | null;
  churchTaxIndicator: string;
  childAllowanceFactor: number;
  elstamStatus: string;
  verificationStatus: "PENDING_REVIEW" | "VERIFIED" | "REJECTED";
  taxIdNr: string | null;
  federalStateCode: string | null;
  source: "MANUAL" | "ELSTAM_SIMULATOR" | "ELSTAM_LIVE";
  versionNumber: number;
  taxFactor: number | null;
  taxFreeAllowanceAnnualEur: number;
  additionalAnnualAmountEur: number;
  singleParentRelief: boolean;
  notes: string | null;
};

export type ElstamEvent = {
  elstamEventId: number;
  employeeId: number;
  employeeName: string;
  taxProfileId: number | null;
  eventType: string;
  channelMode: string;
  status: string;
  sourceVersion: number;
  payloadJson: string | null;
  message: string;
  createdByUserId: string | null;
  createdAtUtc: string;
};

export type TaxCalculationRun = {
  taxRunId: number;
  payrollRunId: number;
  periodId: number;
  periodCode: string;
  legalEntityId: string;
  papVersion: string;
  taxYear: number;
  isRetroRecalculation: boolean;
  status: "CALCULATED" | "BLOCKED" | "OVERRIDDEN";
  totalTaxableBasisEur: number;
  totalLohnsteuerEur: number;
  totalSolzEur: number;
  totalKistEur: number;
  calculatedByUserId: string;
  calculatedAtUtc: string;
};

export type PayrollTaxItem = {
  taxItemId: number;
  taxRunId: number;
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  taxCategory: "LOHNSTEUER" | "SOLIDARITAETSZUSCHLAG" | "KIRCHENSTEUER";
  taxableBasisEur: number;
  taxFreeAllowanceEur: number;
  appliedRateInfo: string | null;
  amountEur: number;
  federalStateCode: string | null;
  churchTaxIndicator: string | null;
  papVersion: string;
};

export type PayrollValidation = {
  validationId: number;
  payrollRunId: number;
  taxRunId: number | null;
  employeeId: number | null;
  employeeCode: string;
  employeeName: string;
  phase: "GROSS" | "TAX" | "LOCK";
  ruleCode: string;
  severity: "BLOCKER" | "WARNING";
  overridable: boolean;
  messageVi: string;
  messageDe: string;
  status: "OPEN" | "RESOLVED" | "OVERRIDDEN";
  overrideReason: string | null;
  overriddenByUserId: string | null;
  overriddenAtUtc: string | null;
  createdAtUtc: string;
};

export type TaxSnapshot = {
  snapshotId: number;
  taxRunId: number;
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  papVersion: string;
  taxProfileVersion: number;
  taxableBasisEur: number;
  taxFreeAllowanceEur: number;
  lohnsteuerEur: number;
  solzEur: number;
  kistEur: number;
  totalTaxEur: number;
  inputSnapshotJson: string;
  traceJson: string;
  createdAtUtc: string;
};

export type TaxRunDetail = {
  run: TaxCalculationRun;
  items: PayrollTaxItem[];
  validations: PayrollValidation[];
  snapshots: TaxSnapshot[];
};

export type TaxOverview = {
  elstamLiveEnabled: boolean;
  supportedPapVersions: string[];
  profiles: EmployeeTaxProfile[];
  elstamEvents: ElstamEvent[];
  taxRuns: TaxCalculationRun[];
  validations: PayrollValidation[];
};

export type GoldenCaseEvaluation = {
  caseId: string;
  title: string;
  papVersion: string;
  taxClass: number;
  monthlyTaxableGrossEur: number;
  federalStateCode: string;
  churchTaxIndicator: string;
  actualLohnsteuerEur: number;
  actualSolzEur: number;
  actualKistEur: number;
  actualTotalTaxEur: number;
  expectedMinLohnsteuerEur: number;
  expectedMaxLohnsteuerEur: number;
  passed: boolean;
};

export const getPayrollOverview = (legalEntityId?: string) =>
  api<PayrollOverview>(`/payroll/overview${legalEntityId ? `?legalEntityId=${encodeURIComponent(legalEntityId)}` : ""}`);

export const createPayrollPeriod = (body: {
  legalEntityId: string;
  periodCode: string;
  periodStart: string;
  periodEnd: string;
  paymentDueDate?: string;
}) => api<PayrollPeriod>("/payroll/periods", "POST", body);

export const createAndComputePayrollRun = (body: {
  periodId: number;
  runType?: "REGULAR" | "RETRO";
  notes?: string;
}) => api<PayrollRunDetail>("/payroll/runs", "POST", body);

export const recomputePayrollRun = (runId: number) =>
  api<PayrollRunDetail>(`/payroll/runs/${runId}/compute`, "POST");

export const getPayrollRunDetail = (runId: number) =>
  api<PayrollRunDetail>(`/payroll/runs/${runId}`);

export const lockPayrollRun = (runId: number) =>
  api<PayrollRun>(`/payroll/runs/${runId}/lock`, "POST");

export const createEarningType = (body: {
  legalEntityId: string;
  code: string;
  nameVi: string;
  nameDe?: string;
  frequency: "RECURRING" | "ONE_TIME";
  defaultAmountEur: number;
  incomeTaxTreatment: string;
  socialInsuranceTreatment: string;
  countsForMinWage: boolean;
}) => api<EarningType>("/payroll/earning-types", "POST", body);

export const updateEarningType = (
  earningTypeId: number,
  body: {
    legalEntityId?: string;
    code: string;
    nameVi: string;
    nameDe?: string;
    frequency: "RECURRING" | "ONE_TIME";
    defaultAmountEur: number;
    incomeTaxTreatment: string;
    socialInsuranceTreatment: string;
    countsForMinWage: boolean;
  },
) => api<EarningType>(`/payroll/earning-types/${earningTypeId}`, "PUT", body);

export const deleteEarningType = (earningTypeId: number) =>
  api<void>(`/payroll/earning-types/${earningTypeId}`, "DELETE");

export const createEmployeeEarning = (body: {
  employeeId: number;
  earningTypeId: number;
  amountEur: number;
  validFrom: string;
  validTo?: string;
  targetPeriodId?: number;
  branchId?: string;
  notes?: string;
}) => api<EmployeeEarning>("/payroll/employee-earnings", "POST", body);

export const cancelEmployeeEarning = (id: number) =>
  api<{ success: boolean }>(`/payroll/employee-earnings/${id}/cancel`, "POST");

export const reviewMinimumWageCheck = (checkId: number, status: "RESOLVED" | "ACKNOWLEDGED", notes?: string) =>
  api<MinimumWageCheck>(`/payroll/minimum-wage/${checkId}/review`, "POST", { status, notes });

export const createCostCenter = (body: {
  legalEntityId: string;
  branchId?: string;
  code: string;
  nameVi: string;
  nameDe?: string;
  departmentCode?: string;
}) => api<CostCenter>("/payroll/cost-centers", "POST", body);

export const updateCostCenter = (
  costCenterId: number,
  body: {
    legalEntityId?: string;
    branchId?: string;
    code: string;
    nameVi: string;
    nameDe?: string;
    departmentCode?: string;
    active?: boolean;
  },
) => api<CostCenter>(`/payroll/cost-centers/${costCenterId}`, "PUT", body);

export const deleteCostCenter = (costCenterId: number) =>
  api<void>(`/payroll/cost-centers/${costCenterId}`, "DELETE");

export const getMyPayslips = () => api<MyPayslipRow[]>("/payroll/my");

export const getTaxOverview = (legalEntityId?: string, payrollRunId?: number) => {
  const p = new URLSearchParams();
  if (legalEntityId) p.set("legalEntityId", legalEntityId);
  if (payrollRunId) p.set("payrollRunId", String(payrollRunId));
  return api<TaxOverview>(`/tax/overview?${p.toString()}`);
};

export const saveEmployeeTaxProfile = (body: {
  employeeId: number;
  validFrom: string;
  validTo?: string;
  taxClass: number;
  churchTaxIndicator: string;
  childAllowanceFactor: number;
  taxIdNr?: string;
  federalStateCode: string;
  taxFactor?: number;
  taxFreeAllowanceAnnualEur: number;
  additionalAnnualAmountEur: number;
  singleParentRelief: boolean;
  verificationStatus?: string;
  notes?: string;
}) => api<EmployeeTaxProfile>("/tax/profiles", "POST", body);

export const simulateElstam = (body: {
  employeeId: number;
  validFrom?: string;
  preferredTaxClass?: number;
  federalStateCode?: string;
}) => api<EmployeeTaxProfile>("/tax/elstam/simulate", "POST", body);

export const attemptLiveElstamSync = (body: { legalEntityId?: string; employeeId?: number }) =>
  api<{ success: boolean; liveEnabled: boolean }>("/tax/elstam/sync-live", "POST", body);

export const calculatePayrollTax = (body: {
  payrollRunId: number;
  papVersion: string;
  isRetroRecalculation: boolean;
}) => api<TaxRunDetail>("/tax/runs", "POST", body);

export const getTaxRunDetail = (taxRunId: number) =>
  api<TaxRunDetail>(`/tax/runs/${taxRunId}`);

export const overridePayrollValidation = (validationId: number, reason: string) =>
  api<PayrollValidation>(`/tax/validations/${validationId}/override`, "POST", { reason });

export const getPapGoldenCases = () => api<GoldenCaseEvaluation[]>("/tax/pap/golden-cases");

// Social Insurance & Deductions API
export type HealthInsuranceFund = {
  fundId: number;
  fundCode: string;
  fundDisplayName: string;
  fundType: "STATUTORY" | "PRIVATE" | "MINIJOB_CENTRAL";
  approvalStatus: string;
  additionalContributionRate: number;
};

export type SocialInsuranceRule = {
  ruleId: number;
  ruleCode: string;
  ruleVersion: string;
  validYear: number;
  effectiveFrom: string;
  effectiveTo: string | null;
  kvGeneralRate: number;
  kvReducedRate: number;
  defaultKvAdditionalRate: number;
  pvBaseRate: number;
  pvChildlessSurchargeRate: number;
  pvChildDiscountPerChild: number;
  rvRate: number;
  avRate: number;
  u1Rate: number;
  u2Rate: number;
  insolvencyU3Rate: number;
  minijobKvEmployerFlatRate: number;
  minijobRvEmployerFlatRate: number;
  minijobRvEmployeeTopupRate: number;
  bbgKvPvMonthlyEur: number;
  bbgRvAvMonthlyEur: number;
  minijobThresholdEur: number;
  midijobUpperEur: number;
  midijobFactorF: number;
  sfnSvevHourlyCapEur: number;
  validationStatus: string;
  sourceReference: string | null;
  active: boolean;
};

export type EmployeeInsuranceProfile = {
  insuranceProfileId: number;
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  legalEntityId: string | null;
  fundId: number | null;
  fundCode: string | null;
  fundDisplayName: string | null;
  fundAdditionalRate: number | null;
  validFrom: string;
  validTo: string | null;
  insuranceCategory: "REGULAR_COMPULSORY" | "MIDIJOB" | "MINIJOB" | "VOLUNTARY_STATUTORY" | "PRIVATE_EXEMPT" | "NOT_DETERMINED";
  pensionCategory: string;
  unemploymentCategory: string;
  careInsuranceCategory: string;
  verificationStatus: "PENDING_REVIEW" | "VERIFIED" | "REJECTED";
  legalBasis: string | null;
  isChildlessSurcharge: boolean;
  eligibleChildrenCount: number;
  kvAdditionalRateOverride: number | null;
  rvExemptionMinijob: boolean;
  notes: string | null;
};

export type ContributionDetail = {
  id: number;
  payrollRunId: number;
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  ruleVersion: string;
  branchType: string;
  assessmentBaseEur: number;
  appliedRate: number;
  amountEur: number;
  capAppliedEur: number | null;
  calculationNote: string | null;
};

export type SvTaxReconciliation = {
  reconId: number;
  payrollRunId: number;
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  itemCode: string;
  grossAmountEur: number;
  taxExemptAmountEur: number;
  svExemptAmountEur: number;
  taxExemptButSvSubjectEur: number;
  svevCapEur: number;
  explanationVi: string;
  explanationDe: string;
  legalBasis: string;
};

export type EmployeeDeduction = {
  deductionId: number;
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  deductionCode: string;
  deductionCategory: "ADVANCE_REPAYMENT" | "MEAL_CO_PAY" | "GARNISHMENT" | "DAMAGE_RECOVERY" | "UNION_DUES" | "OTHER";
  description: string;
  legalBasis: string;
  amountEur: number;
  maxPercentOfNet: number | null;
  validFrom: string;
  validTo: string | null;
  targetPeriodId: number | null;
  approvalStatus: "PENDING_REVIEW" | "APPROVED" | "REJECTED" | "CANCELLED";
  approvedByUserId: string | null;
  approvedAtUtc: string | null;
  rejectionReason: string | null;
};

export type SvEmployeeSummary = {
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  insuranceCategory: string;
  totalEmployeeSvEur: number;
  totalEmployerSvEur: number;
};

export type SvRunResult = {
  payrollRunId: number;
  periodCode: string;
  ruleVersion: string;
  totalEmployeeSvEur: number;
  totalEmployerSvEur: number;
  totalTaxExemptButSvSubjectEur: number;
  employeeSummaries: SvEmployeeSummary[];
  employeeContributions: ContributionDetail[];
  employerContributions: ContributionDetail[];
  reconciliations: SvTaxReconciliation[];
};

export type SocialInsuranceOverview = {
  funds: HealthInsuranceFund[];
  rules: SocialInsuranceRule[];
  profiles: EmployeeInsuranceProfile[];
  deductions: EmployeeDeduction[];
  runResult: SvRunResult | Record<string, never>;
};

export type PayrollNetResult = {
  netResultId: number;
  payrollRunId: number;
  periodId: number;
  periodCode: string;
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  grossPayEur: number;
  incomeTaxEur: number;
  employeeSvEur: number;
  approvedDeductionsEur: number;
  employerSvEur: number;
  netPayEur: number;
  totalEmployerCostEur: number;
  balanceVarianceEur: number;
  isBalanced: boolean;
  anomalyFlag: "OK" | "NEGATIVE_NET" | "HIGH_DEDUCTION" | "ZERO_GROSS" | "UNVERIFIED_SV_OR_TAX";
  anomalyNotes: string | null;
  calculatedAtUtc: string;
};

export type PayslipItem = {
  payslipItemId: number;
  section: "EARNING" | "TAX" | "SOCIAL_INSURANCE" | "DEDUCTION" | "EMPLOYER_CONTRIBUTION";
  itemCode: string;
  labelVi: string;
  labelDe: string;
  quantity: number | null;
  rateEur: number | null;
  amountEur: number;
  taxTreatment: string | null;
  svTreatment: string | null;
};

export type PayslipRevision = {
  revisionId: number;
  payslipId: number;
  previousPayslipId: number | null;
  revisionType: "INITIAL_ISSUE" | "CORRECTION_REISSUE" | "VOID_CANCEL";
  reason: string;
  actorUserId: string;
  createdAtUtc: string;
};

export type PayslipDoc = {
  payslipId: number;
  resultId: number;
  payrollRunId: number;
  periodId: number;
  periodCode: string;
  employeeId: number;
  employeeCodeSnapshot: string | null;
  employeeNameSnapshot: string | null;
  legalEntityName: string | null;
  payslipNumber: string;
  versionNumber: number;
  issueStatus: "NOT_ISSUED" | "ISSUED" | "SUPERSEDED" | "CANCELLED";
  taxClassSnapshot: number | null;
  insuranceCategorySnapshot: string | null;
  grossPayEur: number;
  incomeTaxEur: number;
  employeeSvEur: number;
  deductionsEur: number;
  employerSvEur: number;
  netPayEur: number;
  isImmutable: boolean;
  supersededByPayslipId: number | null;
  issuedByUserId: string | null;
  issuedAtUtc: string | null;
  items: PayslipItem[];
  revisions: PayslipRevision[];
};

export type PayslipAccessLog = {
  accessLogId: number;
  payslipId: number;
  employeeId: number;
  employeeName: string;
  actorUserId: string;
  actionType: "VIEW" | "DOWNLOAD";
  ipAddress: string | null;
  accessedAtUtc: string;
};

export type PayslipNotificationMeta = {
  notificationId: number;
  recipientEmployeeId: number;
  employeeName: string;
  notificationType: string;
  title: string;
  message: string;
  status: string;
  containsSensitiveAmount: boolean;
  createdAtUtc: string;
};

export type PayslipsOverview = {
  netResults: PayrollNetResult[];
  payslips: PayslipDoc[];
  accessLogs: PayslipAccessLog[];
  payslipNotifications: PayslipNotificationMeta[];
};

export const getSocialInsuranceOverview = (legalEntityId?: string, payrollRunId?: number) => {
  const p = new URLSearchParams();
  if (legalEntityId) p.set("legalEntityId", legalEntityId);
  if (payrollRunId) p.set("payrollRunId", String(payrollRunId));
  return api<SocialInsuranceOverview>(`/social-insurance/overview?${p.toString()}`);
};

export const createHealthInsuranceFund = (body: {
  fundCode: string;
  fundDisplayName: string;
  fundType: string;
  additionalContributionRate: number;
}) => api<HealthInsuranceFund>("/social-insurance/funds", "POST", body);

export const updateHealthInsuranceFund = (
  fundId: number,
  body: {
    fundCode: string;
    fundDisplayName: string;
    fundType: string;
    additionalContributionRate: number;
  },
) => api<HealthInsuranceFund>(`/social-insurance/funds/${fundId}`, "PUT", body);

export const deleteHealthInsuranceFund = (fundId: number) =>
  api<void>(`/social-insurance/funds/${fundId}`, "DELETE");

export const createSocialInsuranceRule = (body: Record<string, unknown>) =>
  api<SocialInsuranceRule>("/social-insurance/rules", "POST", body);

export const saveInsuranceProfile = (body: Record<string, unknown>) =>
  api<EmployeeInsuranceProfile>("/social-insurance/profiles", "POST", body);

export const calculateSocialInsurance = (payrollRunId: number, ruleVersion?: string) =>
  api<SvRunResult>("/social-insurance/calculate", "POST", { payrollRunId, ruleVersion });

export const createEmployeeDeduction = (body: {
  employeeId: number;
  deductionCode: string;
  deductionCategory: string;
  description: string;
  legalBasis: string;
  amountEur: number;
  maxPercentOfNet?: number;
  validFrom: string;
  validTo?: string;
  targetPeriodId?: number;
}) => api<EmployeeDeduction>("/social-insurance/deductions", "POST", body);

export const approveEmployeeDeduction = (deductionId: number) =>
  api<EmployeeDeduction>(`/social-insurance/deductions/${deductionId}/approve`, "POST");

export const rejectEmployeeDeduction = (deductionId: number, reason: string) =>
  api<EmployeeDeduction>(`/social-insurance/deductions/${deductionId}/reject`, "POST", { reason });

export const getPayslipsOverview = (legalEntityId?: string, payrollRunId?: number) => {
  const p = new URLSearchParams();
  if (legalEntityId) p.set("legalEntityId", legalEntityId);
  if (payrollRunId) p.set("payrollRunId", String(payrollRunId));
  return api<PayslipsOverview>(`/payslips/overview?${p.toString()}`);
};

export const calculateNetPayRun = (payrollRunId: number) =>
  api<PayrollNetResult[]>("/payslips/calculate-net", "POST", { payrollRunId });

export const issuePayslipsForRun = (payrollRunId: number, notifyEmployees = true) =>
  api<PayslipDoc[]>("/payslips/issue", "POST", { payrollRunId, notifyEmployees });

export const revisePayslipDoc = (payslipId: number, revisionType: "CORRECTION_REISSUE" | "VOID_CANCEL", reason: string) =>
  api<PayslipDoc>(`/payslips/${payslipId}/revise`, "POST", { revisionType, reason });

export const getMyIssuedPayslips = () => api<PayslipDoc[]>("/payslips/my");

export const viewPayslipDoc = (payslipId: number) => api<PayslipDoc>(`/payslips/${payslipId}`);

export const getPayslipDocumentUrl = (payslipId: number) => `/api/v1/payslips/${payslipId}/document`;

// Payroll Operations & Statutory Reporting Types
export type AttendanceDashboardEmployeeRow = {
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  branchId: string;
  branchName: string;
  approvedMinutes: number;
  pendingUnapprovedMinutes: number;
  exceptionTimesheetCount: number;
  nightMinutes: number;
  sundayMinutes: number;
  holidayMinutes: number;
  allowanceTotalEur: number;
};

export type AttendanceDashboardBranchRow = {
  branchId: string;
  branchName: string;
  approvedMinutes: number;
  pendingUnapprovedMinutes: number;
  exceptionTimesheetCount: number;
  openExceptionsCount: number;
  allowanceTotalEur: number;
  readyForPayroll: boolean;
};

export type AttendanceDashboardData = {
  scopeRole: "EMPLOYEE" | "BRANCH_MANAGER" | "HR_CHAIN";
  fromDate: string;
  toDate: string;
  totalApprovedMinutes: number;
  totalPendingUnapprovedMinutes: number;
  totalExceptionTimesheets: number;
  totalOpenExceptions: number;
  totalNightMinutes: number;
  totalSundayMinutes: number;
  totalHolidayMinutes: number;
  totalAllowanceEur: number;
  readyForPayroll: boolean;
  branches: AttendanceDashboardBranchRow[];
  employees: AttendanceDashboardEmployeeRow[];
};

export type RunLifecycleRow = {
  payrollRunId: number;
  periodId: number;
  periodCode: string;
  legalEntityId: string;
  legalEntityName: string;
  runNumber: number;
  runType: "REGULAR" | "RETRO";
  status: "DRAFT" | "GROSS_CALCULATED" | "TAX_CALCULATED" | "VALIDATED" | "APPROVED" | "LOCKED" | "EXPORTED";
  totalGrossEur: number;
  totalNetPayEur: number;
  totalEmployerCostEur: number;
  openBlockerCount: number;
  warningCount: number;
  inputSnapshotJson: string | null;
  ruleVersionsJson: string | null;
  validatedByUserId: string | null;
  validatedAtUtc: string | null;
  approvedByUserId: string | null;
  approvedAtUtc: string | null;
  lockedAtUtc: string | null;
  exportedByUserId: string | null;
  exportedAtUtc: string | null;
};

export type PayrollAdjustment = {
  payrollAdjustmentId: number;
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  sourcePeriodId: number;
  sourcePeriodCode: string;
  targetPeriodId: number;
  targetPeriodCode: string;
  sourceRunId: number | null;
  adjustmentType: string;
  reason: string;
  originalGrossEur: number | null;
  recalculatedGrossEur: number | null;
  originalNetEur: number | null;
  recalculatedNetEur: number | null;
  adjustmentAmountEur: number;
  netVarianceEur: number | null;
  status: "PENDING_REVIEW" | "APPROVED" | "REJECTED" | "APPLIED";
  requestedByUserId: string | null;
  approvedByActorId: string | null;
  approvedAtUtc: string | null;
  rejectedReason: string | null;
  createdAtUtc: string;
};

export type PaymentInstruction = {
  paymentInstructionId: number;
  resultId: number;
  employeeId: number | null;
  employeeNameSnapshot: string | null;
  ibanMasked: string | null;
  bic: string | null;
  amountEur: number;
  endToEndId: string | null;
  remittanceInfo: string | null;
  status: string;
};

export type PaymentBatch = {
  paymentBatchId: number;
  payrollRunId: number;
  legalEntityId: string | null;
  periodCode: string | null;
  batchReference: string;
  status: "DRAFT" | "DRAFT_BLOCKED" | "PENDING_FINANCE_APPROVAL" | "FINANCE_APPROVED" | "EXPORTED" | "REJECTED";
  totalAmountEur: number;
  instructionCount: number;
  bankChannel: string | null;
  preparedByUserId: string | null;
  approvedByUserId: string | null;
  approvedAtUtc: string | null;
  exportedByUserId: string | null;
  exportedAtUtc: string | null;
  sepaXmlChecksum: string | null;
  rejectionReason: string | null;
  createdAtUtc: string;
  instructions: PaymentInstruction[];
};

export type PayrollCloseReport = {
  reportId: number;
  payrollRunId: number;
  legalEntityId: string;
  periodId: number;
  periodCode: string;
  totalGrossEur: number;
  totalIncomeTaxEur: number;
  totalEmployeeSvEur: number;
  totalApprovedDeductionsEur: number;
  totalNetPayEur: number;
  totalEmployerSvEur: number;
  totalEmployerCostEur: number;
  payableTaxFinanzamtEur: number;
  payableSvTotalEur: number;
  journalVarianceEur: number;
  isBalanced: boolean;
  reportStatus: string;
  reconciliationJson: string | null;
  generatedByUserId: string | null;
  generatedAtUtc: string;
};

export type StatutorySubmission = {
  submissionId: number;
  payrollRunId: number;
  submissionKind: "LOHNSTEUER_ANMELDUNG" | "DEUEV" | "BEITRAGSNACHWEIS";
  externalReference: string | null;
  status: "DRAFT_NOT_SUBMITTED" | "PREPARED" | "SUBMITTED" | "ACCEPTED" | "REJECTED";
  channel: string | null;
  responseSummary: string | null;
  legalEntityId: string | null;
  periodCode: string | null;
  requestPayloadJson: string | null;
  responsePayloadJson: string | null;
  rejectionCode: string | null;
  rejectionReason: string | null;
  attemptCount: number;
  lastAttemptByUserId: string | null;
  lastAttemptAtUtc: string | null;
  createdAtUtc: string;
};

export type EmployeeBankAccount = {
  employeeId: number;
  employeeCode: string;
  displayName: string;
  ibanMasked: string;
  bic: string | null;
  hasIban: boolean;
};

export type PayrollOpsOverview = {
  runs: RunLifecycleRow[];
  selectedRunId: number | null;
  validations: PayrollValidation[];
  adjustments: PayrollAdjustment[];
  paymentBatches: PaymentBatch[];
  closeReports: PayrollCloseReport[];
  statutorySubmissions: StatutorySubmission[];
  bankAccounts: EmployeeBankAccount[];
  canWritePayroll: boolean;
  canApproveFinance: boolean;
  canExportPayroll: boolean;
  canSubmitStatutory: boolean;
};

// Governance, Privacy & Audit Types
export type PayrollRuleSet = {
  ruleSetId: number;
  ruleSetCode: string;
  ruleCategory: "GROSS" | "INCOME_TAX" | "SOCIAL_INSURANCE" | "ALLOWANCE";
  effectiveFrom: string;
  effectiveTo: string | null;
  engineVersion: string | null;
  validationStatus: "DRAFT" | "NOT_VALIDATED" | "APPROVED_ACTIVE" | "SUPERSEDED";
  sourceReference: string | null;
  versionNumber: number;
  approvedByUserId: string | null;
  approvedAtUtc: string | null;
  notes: string | null;
};

export type GovernanceAuditLog = {
  auditId: number;
  actorEmail: string;
  actorRole: string | null;
  moduleCategory: string;
  entityName: string;
  entityIdentifier: string;
  actionName: string;
  legalEntityId: string | null;
  summaryVi: string | null;
  summaryDe: string | null;
  oldValueJson: string | null;
  newValueJson: string | null;
  occurredAtUtc: string;
};

export type PrivacyRequest = {
  requestId: number;
  employeeId: number;
  employeeCode: string;
  employeeName: string;
  requestType: "ACCESS_EXPORT" | "RECTIFICATION" | "ERASURE";
  dataCategory: "PAYROLL_TAX" | "HR_MASTER" | "ATTENDANCE" | "BIOMETRIC";
  subjectReason: string;
  status: "SUBMITTED" | "UNDER_DPO_REVIEW" | "APPROVED_FULFILLED" | "BLOCKED_STATUTORY_RETENTION" | "REJECTED";
  statutoryHoldReason: string | null;
  dpoDecisionNotes: string | null;
  exportedPackageJson: string | null;
  reviewedByUserId: string | null;
  requestedAtUtc: string;
  reviewedAtUtc: string | null;
};

export type DataRetentionPolicy = {
  retentionPolicyId: number;
  recordCategory: string;
  retentionMonths: number | null;
  legalBasisReference: string | null;
  approvalStatus: string;
  deletionMethod: string;
  legalHoldActive: boolean;
  legalHoldReason: string | null;
  pseudonymizeAfterMonths: number | null;
  lastReviewedByUserId: string | null;
  lastReviewedAtUtc: string | null;
};

export type RetentionOperationLog = {
  logId: number;
  retentionPolicyId: number;
  recordCategory: string;
  operationType: string;
  affectedRecordsCount: number;
  skippedLegalHoldCount: number;
  summaryVi: string;
  summaryDe: string;
  executedByUserId: string;
  executedAtUtc: string;
};

export type LocalizationResource = {
  resourceId: number;
  resourceKey: string;
  category: string;
  labelDe: string;
  labelVi: string;
  dateFormatPattern: string;
  timeFormatPattern: string;
  decimalSeparator: string;
  currencyCode: string;
  updatedByUserId: string | null;
  updatedAtUtc: string;
};

export type IntegrationIncident = {
  incidentId: number;
  channel: string;
  severity: "INFO" | "WARNING" | "CRITICAL";
  idempotencyKey: string | null;
  summaryVi: string;
  summaryDe: string;
  technicalDetail: string | null;
  status: "OPEN" | "RETRYING" | "RESOLVED";
  retryCount: number;
  resolvedByUserId: string | null;
  createdAtUtc: string;
  resolvedAtUtc: string | null;
};

export type IntegrationOverview = {
  channels: Array<{
    channel: string;
    labelVi: string;
    labelDe: string;
    mode: string;
    healthy: boolean;
    detailVi: string;
  }>;
  importJobs: Array<{
    jobId: number;
    fileName: string;
    jobType: string;
    totalRows: number;
    successRows: number;
    errorRows: number;
    status: string;
    createdByUserId: string | null;
    summaryReport: string | null;
    createdAtUtc: string;
  }>;
  importErrors: Array<{
    errorId: number;
    jobId: number;
    lineNumber: number;
    fieldName: string | null;
    errorMessageVi: string;
    errorMessageDe: string;
    rawValue: string | null;
  }>;
  incidents: IntegrationIncident[];
  idempotencyKeysProcessed: number;
  elstamEventsCount: number;
  statutorySubmissionsCount: number;
};

export type GovernanceOverview = {
  ruleSets: PayrollRuleSet[];
  allowancePolicies: AllowancePolicy[];
  auditLogs: GovernanceAuditLog[];
  canViewAudit: boolean;
  privacyRequests: PrivacyRequest[];
  canManagePrivacy: boolean;
  retentionPolicies: DataRetentionPolicy[];
  retentionLogs: RetentionOperationLog[];
  canManageRetention: boolean;
  localizationResources: LocalizationResource[];
  canManageConfig: boolean;
  integrations: IntegrationOverview | null;
  canManageIntegrations: boolean;
  dataClassificationMatrix: Array<{
    category: string;
    sensitivity: string;
    minimizationVi: string;
    retentionDefault: string;
  }>;
};

export const getAttendanceDashboard = (params?: { fromDate?: string; toDate?: string; legalEntityId?: string; branchId?: string }) => {
  const q = new URLSearchParams();
  if (params?.fromDate) q.set("fromDate", params.fromDate);
  if (params?.toDate) q.set("toDate", params.toDate);
  if (params?.legalEntityId) q.set("legalEntityId", params.legalEntityId);
  if (params?.branchId) q.set("branchId", params.branchId);
  return api<AttendanceDashboardData>(`/payroll-ops/attendance-dashboard?${q.toString()}`);
};

export const getPayrollOpsOverview = (legalEntityId?: string, payrollRunId?: number) => {
  const q = new URLSearchParams();
  if (legalEntityId) q.set("legalEntityId", legalEntityId);
  if (payrollRunId) q.set("payrollRunId", String(payrollRunId));
  return api<PayrollOpsOverview>(`/payroll-ops/overview?${q.toString()}`);
};

export const validatePayrollRunForClose = (runId: number) =>
  api<{ payrollRunId: number; runStatus: string; canClose: boolean; blockerCount: number; warningCount: number; validations: PayrollValidation[] }>(`/payroll-ops/runs/${runId}/validate`, "POST");

export const approvePayrollRunOp = (runId: number) =>
  api<RunLifecycleRow>(`/payroll-ops/runs/${runId}/approve`, "POST");

export const lockPayrollRunOp = (runId: number) =>
  api<PayrollCloseReport>(`/payroll-ops/runs/${runId}/lock`, "POST");

export const exportPayrollRunOp = (runId: number) =>
  api<PayrollCloseReport>(`/payroll-ops/runs/${runId}/export`, "POST");

export const createRetroAdjustment = (body: {
  sourceRunId: number;
  targetPeriodId: number;
  employeeId: number;
  adjustmentType: string;
  recalculatedGrossEur?: number;
  recalculatedNetEur?: number;
  adjustmentAmountEur?: number;
  reason: string;
}) => api<PayrollAdjustment>("/payroll-ops/adjustments", "POST", body);

export const approveRetroAdjustment = (adjustmentId: number) =>
  api<PayrollAdjustment>(`/payroll-ops/adjustments/${adjustmentId}/approve`, "POST");

export const rejectRetroAdjustment = (adjustmentId: number, reason: string) =>
  api<PayrollAdjustment>(`/payroll-ops/adjustments/${adjustmentId}/reject`, "POST", { reason });

export const updateEmployeeBankAccount = (employeeId: number, iban: string, bic?: string) =>
  api<EmployeeBankAccount>(`/payroll-ops/employees/${employeeId}/bank`, "POST", { iban, bic });

export const preparePaymentBatch = (payrollRunId: number, bankChannel: string) =>
  api<PaymentBatch>("/payroll-ops/payment-batches", "POST", { payrollRunId, bankChannel });

export const approvePaymentBatch = (batchId: number) =>
  api<PaymentBatch>(`/payroll-ops/payment-batches/${batchId}/approve`, "POST");

export const rejectPaymentBatch = (batchId: number, reason: string) =>
  api<PaymentBatch>(`/payroll-ops/payment-batches/${batchId}/reject`, "POST", { reason });

export const getSepaXmlUrl = (batchId: number) => `/api/v1/payroll-ops/payment-batches/${batchId}/sepa-xml`;

export const generateCloseReport = (runId: number) =>
  api<PayrollCloseReport>(`/payroll-ops/close-reports/${runId}`, "POST");

export const getCloseReportDocUrl = (runId: number) => `/api/v1/payroll-ops/close-reports/${runId}/document`;

export const createAndSubmitStatutory = (body: { payrollRunId: number; submissionKind: string; channel?: string; simulateRejection?: boolean }) =>
  api<StatutorySubmission>("/payroll-ops/submissions", "POST", body);

export const resubmitStatutory = (submissionId: number, simulateRejection = false) =>
  api<StatutorySubmission>(`/payroll-ops/submissions/${submissionId}/resubmit`, "POST", { simulateRejection });

export const getGovernanceOverview = (legalEntityId?: string) => {
  const q = new URLSearchParams();
  if (legalEntityId) q.set("legalEntityId", legalEntityId);
  return api<GovernanceOverview>(`/governance/overview?${q.toString()}`);
};

export const createRuleSet = (body: {
  ruleSetCode: string;
  ruleCategory: string;
  effectiveFrom: string;
  effectiveTo?: string;
  engineVersion?: string;
  sourceReference?: string;
  notes?: string;
}) => api<PayrollRuleSet>("/governance/rule-sets", "POST", body);

export const approveRuleSet = (ruleSetId: number) =>
  api<PayrollRuleSet>(`/governance/rule-sets/${ruleSetId}/approve`, "POST");

export const getAuditLogs = (params?: { category?: string; action?: string; search?: string }) => {
  const q = new URLSearchParams();
  if (params?.category) q.set("category", params.category);
  if (params?.action) q.set("action", params.action);
  if (params?.search) q.set("search", params.search);
  return api<GovernanceAuditLog[]>(`/governance/audit-logs?${q.toString()}`);
};

export const submitPrivacyRequest = (body: { requestType: string; dataCategory: string; subjectReason: string }) =>
  api<PrivacyRequest>("/governance/privacy-requests", "POST", body);

export const getMyPrivacyRequests = () => api<PrivacyRequest[]>("/governance/privacy-requests/my");

export const reviewPrivacyRequest = (requestId: number, decision: "APPROVE" | "REJECT", dpoDecisionNotes: string) =>
  api<PrivacyRequest>(`/governance/privacy-requests/${requestId}/review`, "POST", { decision, dpoDecisionNotes });

export const updateRetentionPolicy = (policyId: number, body: { retentionMonths?: number; pseudonymizeAfterMonths?: number; approvalStatus?: string; deletionMethod?: string; legalBasisReference?: string }) =>
  api<DataRetentionPolicy>(`/governance/retention/${policyId}`, "PUT", body);

export const toggleLegalHold = (policyId: number, active: boolean, reason?: string) =>
  api<DataRetentionPolicy>(`/governance/retention/${policyId}/legal-hold`, "POST", { active, reason });

export const executeRetentionEvaluation = (policyId: number) =>
  api<RetentionOperationLog>(`/governance/retention/${policyId}/execute`, "POST");

export const saveLocalizationResource = (body: {
  resourceKey: string;
  category: string;
  labelDe: string;
  labelVi: string;
  dateFormatPattern: string;
  timeFormatPattern: string;
  decimalSeparator: string;
  currencyCode: string;
}) => api<LocalizationResource>("/governance/localization", "POST", body);

export const retryIntegrationIncident = (incidentId: number) =>
  api<IntegrationIncident>(`/governance/integrations/incidents/${incidentId}/retry`, "POST");

export const resolveIntegrationIncident = (incidentId: number) =>
  api<IntegrationIncident>(`/governance/integrations/incidents/${incidentId}/resolve`, "POST");






