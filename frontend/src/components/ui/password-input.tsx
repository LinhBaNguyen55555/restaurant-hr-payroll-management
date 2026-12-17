import { forwardRef, useState, type InputHTMLAttributes, type ReactNode } from "react";
import { Eye, EyeOff } from "lucide-react";
import { useI18n } from "../../lib/i18n-data";

export interface PasswordInputProps extends Omit<InputHTMLAttributes<HTMLInputElement>, "type"> {
  leadingIcon?: ReactNode;
}

/**
 * Shared password field with an accessible visibility toggle button and optional leading icon.
 */
export const PasswordInput = forwardRef<HTMLInputElement, PasswordInputProps>(
  function PasswordInput({ leadingIcon, className = "", disabled, ...rest }, ref) {
    const { lang } = useI18n();
    const [visible, setVisible] = useState(false);
    const label = visible
      ? (lang === "vi" ? "Ẩn mật khẩu" : "Passwort verbergen")
      : (lang === "vi" ? "Hiện mật khẩu" : "Passwort anzeigen");

    return (
      <div className={leadingIcon ? "input-with-icon password-input-wrap" : "password-input-wrap"}>
        {leadingIcon}
        <input
          {...rest}
          ref={ref}
          type={visible ? "text" : "password"}
          disabled={disabled}
          className={className}
        />
        <button
          type="button"
          className="password-toggle-btn"
          aria-label={label}
          aria-pressed={visible}
          title={label}
          disabled={disabled}
          onMouseDown={(e) => e.preventDefault()}
          onClick={() => setVisible((prev) => !prev)}
        >
          {visible ? <EyeOff size={17} aria-hidden="true" /> : <Eye size={17} aria-hidden="true" />}
        </button>
      </div>
    );
  },
);
