package com.bsgai.clickhouseops.exception;

import org.springframework.http.HttpStatus;

public enum ApiErrorCode {
    VALIDATION_ERROR(HttpStatus.BAD_REQUEST, "-400001", "参数校验错误"),
    REQUEST_FORMAT_ERROR(HttpStatus.BAD_REQUEST, "-400002", "请求格式错误"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "-404001", "接口不存在"),
    METHOD_NOT_SUPPORTED(HttpStatus.METHOD_NOT_ALLOWED, "-405001", "请求方法不支持"),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "-415001", "媒体类型不支持"),
    CLUSTER_NOT_FOUND(HttpStatus.NOT_FOUND, "-404101", "集群不存在"),
    TASK_NOT_FOUND(HttpStatus.NOT_FOUND, "-404102", "任务不存在"),
    KUBERNETES_NAMESPACE_NOT_FOUND(HttpStatus.NOT_FOUND, "-404103", "Kubernetes Namespace 不存在"),
    CREDENTIAL_NOT_FOUND(HttpStatus.NOT_FOUND, "-404104", "凭据不存在或 Secret 不可安全读取"),
    DIAGNOSIS_NOT_FOUND(HttpStatus.NOT_FOUND, "-404105", "诊断记录不存在"),
    ACTIVE_TASK_CONFLICT(HttpStatus.CONFLICT, "-409101", "集群已有任务执行中"),
    CLUSTER_NAME_CONFLICT(HttpStatus.CONFLICT, "-409102", "集群名称冲突"),
    CLUSTER_RESIDUAL_RESOURCE_EXISTS(HttpStatus.CONFLICT, "-409103", "存在同名残留 Kubernetes 资源"),
    CLUSTER_DELETE_STATE_CONFLICT(HttpStatus.CONFLICT, "-409104", "当前集群状态不允许删除"),
    CREDENTIAL_STATE_CONFLICT(HttpStatus.CONFLICT, "-409105", "当前凭据状态不允许该操作"),
    CLUSTER_DIAGNOSIS_STATE_CONFLICT(HttpStatus.CONFLICT, "-409106", "当前集群状态不允许诊断"),
    CLUSTER_ROLLING_RESTART_STATE_CONFLICT(HttpStatus.CONFLICT, "-409107", "当前集群状态不允许滚动重启"),
    CLUSTER_SCALE_UP_STATE_CONFLICT(HttpStatus.CONFLICT, "-409108", "当前集群状态或副本数不允许扩容"),
    KUBERNETES_RESOURCE_READ_FAILED(HttpStatus.BAD_GATEWAY, "-502101", "Kubernetes 资源读取失败"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "-620", "Java 内部系统异常");

    private final HttpStatus httpStatus;
    private final String code;
    private final String fallbackMessage;

    ApiErrorCode(HttpStatus httpStatus, String code, String fallbackMessage) {
        this.httpStatus = httpStatus;
        this.code = code;
        this.fallbackMessage = fallbackMessage;
    }

    public HttpStatus httpStatus() {
        return httpStatus;
    }

    public String code() {
        return code;
    }

    public String fallbackMessage() {
        return fallbackMessage;
    }
}
