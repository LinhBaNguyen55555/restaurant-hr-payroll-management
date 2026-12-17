import type {
  PasskeyAssertionOptions,
  PasskeyAssertionPayload,
  PasskeyCreationOptions,
  PasskeyRegisterVerifyPayload,
} from "./api";

const IPV4_REGEX = /^\d{1,3}(\.\d{1,3}){3}$/;

export function isIpHostname(hostname: string): boolean {
  if (!hostname) return false;
  if (hostname.includes(":") || hostname.startsWith("[")) return true;
  return IPV4_REGEX.test(hostname);
}

export function isPlatformPasskeySupported(): boolean {
  if (typeof window === "undefined" || typeof navigator === "undefined") return false;
  return (
    typeof window.PublicKeyCredential !== "undefined" &&
    typeof navigator.credentials?.create === "function" &&
    typeof navigator.credentials?.get === "function"
  );
}

export function isWebAuthnDomainCompatible(): boolean {
  if (!isPlatformPasskeySupported()) return false;
  if (typeof window === "undefined") return false;
  const { protocol, hostname } = window.location;
  if (isIpHostname(hostname)) return false;
  if (protocol === "https:") return true;
  return protocol === "http:" && (hostname === "localhost" || hostname.endsWith(".localhost"));
}

export async function checkPlatformAuthenticatorAvailable(): Promise<boolean> {
  if (!isWebAuthnDomainCompatible()) return false;
  try {
    if (typeof PublicKeyCredential.isUserVerifyingPlatformAuthenticatorAvailable === "function") {
      return await PublicKeyCredential.isUserVerifyingPlatformAuthenticatorAvailable();
    }
    return true;
  } catch {
    return false;
  }
}

export function base64UrlToUint8Array(base64Url: string): Uint8Array<ArrayBuffer> {
  const normalized = base64Url.replace(/-/g, "+").replace(/_/g, "/");
  const padding = normalized.length % 4 === 0 ? "" : "=".repeat(4 - (normalized.length % 4));
  const binary = atob(normalized + padding);
  const bytes = new Uint8Array(new ArrayBuffer(binary.length));
  for (let i = 0; i < binary.length; i += 1) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes;
}

export function arrayBufferToBase64Url(buffer: ArrayBuffer): string {
  const bytes = new Uint8Array(buffer);
  let binary = "";
  const chunkSize = 0x8000;
  for (let i = 0; i < bytes.length; i += chunkSize) {
    const slice = bytes.subarray(i, Math.min(i + chunkSize, bytes.length));
    binary += String.fromCharCode(...slice);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

export function detectDeviceLabel(vi: boolean): string {
  if (typeof navigator === "undefined") return vi ? "Thiết bị cá nhân" : "Persönliches Gerät";
  const ua = navigator.userAgent || "";
  if (/iPhone/i.test(ua)) return vi ? "iPhone · Face ID / Touch ID" : "iPhone · Face ID / Touch ID";
  if (/iPad/i.test(ua)) return vi ? "iPad · Face ID / Touch ID" : "iPad · Face ID / Touch ID";
  if (/Android/i.test(ua)) return vi ? "Android · Vân tay / Sinh trắc học" : "Android · Fingerabdruck";
  if (/Macintosh|Mac OS X/i.test(ua)) return "Mac · Touch ID";
  if (/Windows/i.test(ua)) return "Windows · Windows Hello";
  return vi ? "Thiết bị cá nhân" : "Persönliches Gerät";
}

function mapWebAuthnError(err: unknown, vi: boolean): Error {
  const domErr = err as { name?: string; message?: string };
  if (domErr?.name === "NotAllowedError") {
    return new Error(
      vi
        ? "Bạn đã hủy hoặc quá thời gian xác thực Face ID / Vân tay trên thiết bị."
        : "Face ID / Fingerabdruck-Abfrage wurde abgebrochen oder ist abgelaufen.",
    );
  }
  if (domErr?.name === "InvalidStateError") {
    return new Error(
      vi
        ? "Thiết bị này đã được đăng ký khóa Face ID / Vân tay trước đó."
        : "Dieses Gerät ist bereits mit einem Passkey registriert.",
    );
  }
  if (domErr?.name === "SecurityError") {
    return new Error(
      vi
        ? "Tên miền hiện tại chưa hỗ trợ Face ID / Vân tay (hãy mở qua HTTPS hoặc localhost)."
        : "Die aktuelle URL unterstützt kein WebAuthn (HTTPS oder localhost erforderlich).",
    );
  }
  if (domErr?.name === "NotSupportedError") {
    return new Error(
      vi
        ? "Thiết bị hoặc trình duyệt này chưa bật khóa màn hình / Face ID / Touch ID hoặc chưa hỗ trợ Passkey."
        : "Dieses Gerät oder dieser Browser unterstützt Passkeys bzw. die Gerätesperre noch nicht.",
    );
  }
  return err instanceof Error
    ? err
    : new Error(vi ? "Không thể kết nối xác thực sinh trắc học thiết bị." : "Gerätebiometrie fehlgeschlagen.");
}

export async function createPlatformPasskey(
  options: PasskeyCreationOptions,
  vi: boolean,
  customLabel?: string,
): Promise<PasskeyRegisterVerifyPayload> {
  if (!isWebAuthnDomainCompatible()) {
    throw new Error(
      vi
        ? "Face ID / Vân tay chỉ hoạt động trên liên kết HTTPS (iPhone/Android) hoặc http://localhost (máy tính)."
        : "Face ID / Fingerabdruck funktioniert nur über HTTPS oder http://localhost.",
    );
  }
  try {
    const cred = (await navigator.credentials.create({
      publicKey: {
        challenge: base64UrlToUint8Array(options.challenge),
        rp: {
          id: options.rpId,
          name: options.rpName,
        },
        user: {
          id: base64UrlToUint8Array(options.user.id),
          name: options.user.name,
          displayName: options.user.displayName,
        },
        pubKeyCredParams: [
          { type: "public-key", alg: -7 },
          { type: "public-key", alg: -257 },
        ],
        authenticatorSelection: {
          authenticatorAttachment: "platform",
          userVerification: "required",
          residentKey: "preferred",
          requireResidentKey: false,
        },
        excludeCredentials: (options.excludeCredentials || []).map((c) => ({
          id: base64UrlToUint8Array(c.id),
          type: "public-key" as const,
          transports: c.transports as AuthenticatorTransport[] | undefined,
        })),
        timeout: options.timeoutMs || 60_000,
        attestation: "none",
      },
    })) as PublicKeyCredential | null;

    if (!cred) {
      throw new Error(vi ? "Thiết bị không trả về khóa Passkey." : "Kein Passkey vom Gerät erhalten.");
    }
    const resp = cred.response as AuthenticatorAttestationResponse & {
      getPublicKey?: () => ArrayBuffer | null;
      getPublicKeyAlgorithm?: () => number;
      getTransports?: () => string[];
    };
    const spkiBuf = typeof resp.getPublicKey === "function" ? resp.getPublicKey() : null;
    const alg = typeof resp.getPublicKeyAlgorithm === "function" ? resp.getPublicKeyAlgorithm() : -7;
    const transports = typeof resp.getTransports === "function" ? resp.getTransports() : ["internal"];

    return {
      challengeId: options.challengeId,
      credentialId: arrayBufferToBase64Url(cred.rawId),
      clientDataJson: arrayBufferToBase64Url(resp.clientDataJSON),
      attestationObject: arrayBufferToBase64Url(resp.attestationObject),
      publicKeySpkiBase64: spkiBuf ? arrayBufferToBase64Url(spkiBuf) : undefined,
      publicKeyAlgorithm: alg,
      deviceLabel: customLabel?.trim() || detectDeviceLabel(vi),
      transports,
    };
  } catch (err) {
    throw mapWebAuthnError(err, vi);
  }
}

export async function assertPlatformPasskey(
  options: PasskeyAssertionOptions,
  vi: boolean,
): Promise<PasskeyAssertionPayload> {
  if (!isWebAuthnDomainCompatible()) {
    throw new Error(
      vi
        ? "Face ID / Vân tay chỉ hoạt động trên liên kết HTTPS hoặc http://localhost."
        : "Face ID / Fingerabdruck erfordert HTTPS oder http://localhost.",
    );
  }
  try {
    const assertion = (await navigator.credentials.get({
      publicKey: {
        challenge: base64UrlToUint8Array(options.challenge),
        rpId: options.rpId,
        allowCredentials: (options.allowCredentials || []).map((c) => ({
          id: base64UrlToUint8Array(c.id),
          type: "public-key" as const,
          transports: c.transports as AuthenticatorTransport[] | undefined,
        })),
        userVerification: "required",
        timeout: options.timeoutMs || 60_000,
      },
    })) as PublicKeyCredential | null;

    if (!assertion) {
      throw new Error(vi ? "Không nhận được xác thực từ thiết bị." : "Keine Bestätigung vom Gerät.");
    }
    const resp = assertion.response as AuthenticatorAssertionResponse;
    return {
      challengeId: options.challengeId,
      credentialId: arrayBufferToBase64Url(assertion.rawId),
      clientDataJson: arrayBufferToBase64Url(resp.clientDataJSON),
      authenticatorData: arrayBufferToBase64Url(resp.authenticatorData),
      signature: arrayBufferToBase64Url(resp.signature),
    };
  } catch (err) {
    throw mapWebAuthnError(err, vi);
  }
}
