import type { Workspace } from "./api";

export function workspaceKind(data: Workspace) {
  const roles = data.user.roles;
  if (roles.includes("SYSTEM_ADMIN")) return "admin";
  if (roles.includes("RESTAURANT_MANAGER")) return "manager";
  if (
    data.permissions.includes("org.read") ||
    data.permissions.includes("workforce.read") ||
    data.permissions.includes("allowance.read") ||
    data.permissions.includes("payroll.read")
  )
    return "office";
  if (data.selfPostings?.some((p) => p.positionCode === "KITCHEN"))
    return "kitchen";
  return "employee";
}

export const workspaceNames = {
  admin: { vi: "Trung tâm quản trị", de: "Admin-Portal" },
  manager: { vi: "Vận hành chi nhánh", de: "Betriebsleitung" },
  kitchen: { vi: "Điều phối bếp", de: "Küchenbereich" },
  employee: { vi: "Cổng nhân viên", de: "Mitarbeiter-Portal" },
  office: { vi: "Văn phòng nhân sự", de: "HR & Fachbereich" },
} as const;
