package com.linkly.service.keygen;

import org.springframework.stereotype.Service;

@Service
public class ShortCodeGenerator {

    private final IdRangeService idRangeService;

    public ShortCodeGenerator(IdRangeService idRangeService) {
        this.idRangeService = idRangeService;
    }

    /**
     * Generates a collision-free 7-character Base62 short code.
     */
    public String generate() {
        long nextId = idRangeService.getNextId();
        return Base62Encoder.encode(nextId);
    }
}
