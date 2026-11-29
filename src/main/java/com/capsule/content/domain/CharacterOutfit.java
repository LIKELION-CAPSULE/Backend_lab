package com.capsule.content.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 메이트 의상 (character_outfits, ADR 0041). 에피소드가 code로 가리킨다. model이 없으면 메이트 기본 모델 */
@Entity
@Table(name = "character_outfits")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CharacterOutfit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private long characterId;
    private String code;
    private String name;
    private String imageUrl;

    @ManyToOne
    @JoinColumn(name = "model_id")
    private Live2dModel model;

    private int sortOrder;
    private boolean isActive;
}
