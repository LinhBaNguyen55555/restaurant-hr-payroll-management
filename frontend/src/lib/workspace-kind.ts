import type { Workspace } from "./api";

export function workspaceKind(data: Workspace) {
  const roles = data.user.roles;
  if (roles.includes("SYSTEM_ADMIN")) return "admin";
  if (roles.includes("RESTAURANT_MANAGER")) return "manager";
  if (
    data.permissions.includes("org.read") ||
    data.permissions.includes("workforce.read") ||
    data.permissions.includes("allowance.read")
  )
    return "office";
  if (data.selfPostings?.some((p) => p.positionCode === "KITCHEN"))
    return "kitchen";
  return "employee";
}

export const workspaceNames = {
  admin: { vi: "Quản trị hệ thống", de: "Systemverwaltung" },
  manager: { vi: "Điều hành nhà hàng", de: "Restaurantleitung" },
  kitchen: { vi: "Không gian bếp", de: "Küchendienst" },
  employee: { vi: "Không gian nhân viên", de: "Mein Dienst" },
  office: { vi: "Không gian nghiệp vụ", de: "Fachbereich" },
} as const;
