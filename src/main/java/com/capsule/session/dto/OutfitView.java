package com.capsule.session.dto;

import com.capsule.content.api.ContentTypes.OutfitInfo;

/** 이 연결의 의상 (api.md 16 · 17 outfit, ADR 0041). imageUrl = 의상 그림, 없으면 null */
public record OutfitView(String code, String name, String imageUrl) {

    public static OutfitView of(OutfitInfo o) {
        return new OutfitView(o.code(), o.name(), o.imageUrl());
    }
}
