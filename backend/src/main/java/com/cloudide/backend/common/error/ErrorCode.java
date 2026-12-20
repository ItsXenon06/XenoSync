package com.cloudide.backend.common.error;

public enum ErrorCode {
    UNAUTHORIZED("unauthorized"),
    FORBIDDEN("forbidden"),
    ADMIN_REQUIRED("admin_required"),
    ACCOUNT_INACTIVE("account_inactive"),
    INSUFFICIENT_ROLE("insufficient_role"),
    PROJECT_NOT_FOUND("project_not_found"),
    PROJECT_FROZEN("project_frozen"),
    PROJECT_ARCHIVED("project_archived"),
    INVALID_CREDENTIALS("invalid_credentials"),
    EMAIL_NOT_VERIFIED("email_not_verified"),
    INVALID_REFRESH_TOKEN("invalid_refresh_token"),
    REFRESH_RACE("refresh_race"),
    REFRESH_REUSE_DETECTED("refresh_reuse_detected"),
    REFRESH_EXPIRED("refresh_expired"),
    INVALID_TOKEN("invalid_token"),
    INVALID_PASSWORD("invalid_password"),
    TOS_REQUIRED("tos_required"),
    USERNAME_UNAVAILABLE("username_unavailable"),
    SIGNUP_EXPIRED("signup_expired"),
    OAUTH_FAILED("oauth_failed"),
    NO_VERIFIED_EMAIL("no_verified_email"),
    CSRF_ORIGIN_REJECTED("csrf_origin_rejected"),
    RATE_LIMITED("rate_limited"),
    INTERNAL_FORBIDDEN("internal_forbidden"),
    INTERNAL_UNAUTHORIZED("internal_unauthorized"),
    INVALID_WORKSPACE_ID("invalid_workspace_id"),
    VALIDATION_ERROR("validation_error"),
    INVALID_JSON("invalid_json"),
    UNSUPPORTED_MEDIA_TYPE("unsupported_media_type"),
    INVALID_PARAMETER("invalid_parameter"),
    NOT_FOUND("not_found"),
    METHOD_NOT_ALLOWED("method_not_allowed"),
    INTERNAL_ERROR("internal_error");

    private final String code;

    ErrorCode(String code) {
        this.code = code;
    }

    public String value() {
        return code;
    }
}
