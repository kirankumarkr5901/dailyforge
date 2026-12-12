/** Shapes returned by the API. Mirrors the backend's identity DTOs. */

export interface ApiError {
  code: ApiErrorCode;
  message: string;
  field: string | null;
  details: Record<string, unknown>;
}

/**
 * The stable enum the backend promises (spec §4.7). The frontend maps a code to copy;
 * it never shows the server's message directly, so a wording change on either side
 * cannot break the other.
 */
export type ApiErrorCode =
  | 'AUTH_REQUIRED'
  | 'AUTH_INVALID_CREDENTIALS'
  | 'AUTH_TOKEN_EXPIRED'
  | 'AUTH_EMAIL_TAKEN'
  | 'FORBIDDEN'
  | 'NOT_FOUND'
  | 'VALIDATION_FAILED'
  | 'HABIT_LOCKED'
  | 'ENTRY_LOCKED'
  | 'OUT_OF_RANGE'
  | 'DAILY_CAP_REACHED'
  | 'IDEMPOTENCY_CONFLICT'
  /** Written against a copy another device has since changed; re-read, never retry. */
  | 'STALE_WRITE'
  /** A structural change while "Enable edit" is off. Logging is never refused for this. */
  | 'EDITING_LOCKED'
  | 'CONFLICT'
  | 'INTERNAL_ERROR'
  | 'NETWORK';

export interface UserSettings {
  timeZone: string;
  unitSystem: 'METRIC' | 'IMPERIAL';
  theme: 'SYSTEM' | 'LIGHT' | 'DARK';
  weekStart: string;
  commitmentBonus: number;
  heightCm: number | null;
  /** Daily steps target, 8,000 unless changed. */
  stepsTarget: number;
  reminderTime: string | null;
  /** Optional: fitness age and the birthday theme appear once it's set. */
  birthDate: string | null;
  /** How reminders and a few toasts are worded. */
  coachVoice: CoachVoice;
  onboardingCompletedAt: string | null;
  /** "Enable edit": while false the server refuses structural changes (EDITING_LOCKED). */
  editingEnabled: boolean;
  /** Features switched off for now (Settings → Features). */
  disabledFeatures: string[];
  /** Echoed back on edit so a stale device cannot overwrite a newer one. */
  version: number;
}

export interface CurrentUser {
  id: string;
  email: string;
  displayName: string;
  hasPassword: boolean;
  googleLinked: boolean;
  settings: UserSettings;
}

export interface AuthResponse {
  accessToken: string;
  expiresInSeconds: number;
  refreshToken: string;
  user: CurrentUser;
}

/** Which sign-in methods this deployment actually offers. */
export interface AuthCapabilities {
  passwordEnabled: boolean;
  googleEnabled: boolean;
  /** Null when Google is off. Public by design — it ships in the bundle either way. */
  googleClientId: string | null;
}

export interface SignupPayload {
  email: string;
  password: string;
  displayName: string;
  timeZone: string;
}

export interface LoginPayload {
  email: string;
  password: string;
}

export type CoachVoice = 'STANDARD' | 'SERGEANT' | 'ZEN' | 'SARCASTIC';

export interface UpdateSettingsPayload {
  timeZone?: string;
  unitSystem?: string;
  theme?: string;
  commitmentBonus?: number;
  heightCm?: number;
  stepsTarget?: number;
  reminderTime?: string;
  onboardingCompleted?: boolean;
  editingEnabled?: boolean;
  birthDate?: string;
  clearBirthDate?: boolean;
  coachVoice?: CoachVoice;
}
