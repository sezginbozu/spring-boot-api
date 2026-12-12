package com.social.base.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import com.social.base.entity.dto.ChatPayloads.PlaceArea;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.Map;

@Embeddable
public class ProfilePlaces {
    @Column(name = "place_current", length = 100)
    private String current;
    @Column(name = "place_past", length = 100)
    private String past;
    @Column(name = "place_upcoming", length = 100)
    private String upcoming;
    @Column(name = "place_wishlist", length = 100)
    private String wishlist;
    @Column(name = "place_share")
    private Boolean shareEnabled;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "place_areas")
    private Map<String, PlaceArea> areas;

    protected ProfilePlaces() {}

    public ProfilePlaces(String current, String past, String upcoming, String wishlist, boolean share, Map<String, PlaceArea> areas) {
        this.current = current;
        this.past = past;
        this.upcoming = upcoming;
        this.wishlist = wishlist;
        this.shareEnabled = share;
        this.areas = areas;
    }

    public String current() { return current; }
    public String past() { return past; }
    public String upcoming() { return upcoming; }
    public String wishlist() { return wishlist; }
    public Map<String, PlaceArea> areas() { return areas == null ? Map.of() : Map.copyOf(areas); }
    public boolean share() { return Boolean.TRUE.equals(shareEnabled); }
}
