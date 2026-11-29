package com.capsule.content.adapter;

import com.capsule.content.api.ContentTypes.OutfitInfo;
import com.capsule.content.api.OutfitQuery;
import com.capsule.content.repository.CharacterOutfitRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class OutfitQueryAdapter implements OutfitQuery {

    private final CharacterOutfitRepository outfits;
    private final ContentMapper mapper;

    @Override
    public List<OutfitInfo> outfits(long mateId) {
        return outfits.findByCharacterIdAndIsActiveTrueOrderBySortOrderAscIdAsc(mateId).stream()
                .map(o -> new OutfitInfo(
                        o.getCode(),
                        o.getName(),
                        o.getImageUrl() == null ? null : mapper.asset(o.getImageUrl()),
                        o.getModel() == null ? null : mapper.model(o.getModel())))
                .toList();
    }
}
