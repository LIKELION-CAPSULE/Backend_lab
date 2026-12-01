package com.capsule.user.dto;

/** api.md 57. agreed는 필수, termVersionId는 동의할 때만 필수 (철회 때는 보내도 쓰지 않음) */
public record ConsentRequest(Boolean agreed, Long termVersionId) {}
