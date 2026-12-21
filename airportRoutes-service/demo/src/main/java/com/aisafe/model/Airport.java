package com.aisafe.model;

import jakarta.persistence.*;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Entity
@Table(name = "airports")
public class Airport {

    private static final String DEFAULT_CERTIFICATION_CATEGORY = "CAT_II";
    private static final int DEFAULT_HOURLY_SLOT_CAPACITY = 10;

    private static final Map<String, Integer> CAT_HIERARCHY = Map.of(
            "CAT_I", 1,
            "CAT_II", 2,
            "CAT_III", 3
    );

    private static final Map<String, Integer> ICAO_CODE_HIERARCHY = Map.of(
            "CODE_A", 1,
            "CODE_B", 2,
            "CODE_C", 3,
            "CODE_D", 4,
            "CODE_E", 5,
            "CODE_F", 6
    );

    @EmbeddedId
    private IataCode iataCode;

    private String name;
    private String city;
    private String country;
    private String timezone;
    private String status;

    // --- NOVO (Assignment 3 / T2 e variante R0) ---
    @Column(name = "certification_category", length = 30)
    private String certificationCategory = DEFAULT_CERTIFICATION_CATEGORY;

    @Column(name = "hourly_slot_capacity")
    private Integer hourlySlotCapacity = DEFAULT_HOURLY_SLOT_CAPACITY;

    @Column(name = "curfew_start_local")
    private LocalTime curfewStartLocal;

    @Column(name = "curfew_end_local")
    private LocalTime curfewEndLocal;

    @Embedded
    private ContactInfo contactInfo;

    @Embedded
    private OperatingHours operatingHours;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "airport_iata")
    private List<Facility> facilities = new ArrayList<>();

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "airport_iata")
    private List<MediaImage> images = new ArrayList<>();

    protected Airport() {}

    public Airport(IataCode iataCode, String name, String city, String country, String timezone, String status) {
        this.iataCode = iataCode;
        this.name = name;
        this.city = city;
        this.country = country;
        this.timezone = timezone;
        this.certificationCategory = DEFAULT_CERTIFICATION_CATEGORY;
        this.hourlySlotCapacity = DEFAULT_HOURLY_SLOT_CAPACITY;
        this.updateStatus(status);
    }

    public void updateStatus(String newStatus) {
        if (newStatus == null) {
            throw new IllegalArgumentException("O estado do aeroporto não pode ser nulo.");
        }
        String statusUpper = newStatus.toUpperCase();
        if (!statusUpper.matches("^(OPERATIONAL|CLOSED|UNDER_MAINTENANCE)$")) {
            throw new IllegalArgumentException("Estado inválido. Escolha: OPERATIONAL, CLOSED, UNDER_MAINTENANCE");
        }
        this.status = statusUpper;
    }

    public void updateOperationalConstraints(String certificationCategory,
                                             Integer hourlySlotCapacity,
                                             LocalTime curfewStartLocal,
                                             LocalTime curfewEndLocal) {
        if (certificationCategory == null || certificationCategory.isBlank()) {
            throw new IllegalArgumentException("A categoria de certificação é obrigatória.");
        }
        if (hourlySlotCapacity == null || hourlySlotCapacity < 1) {
            throw new IllegalArgumentException("A capacidade de slots por hora tem de ser >= 1.");
        }
        if ((curfewStartLocal == null) != (curfewEndLocal == null)) {
            throw new IllegalArgumentException("curfewStartLocal e curfewEndLocal têm de ser ambos definidos ou ambos nulos.");
        }
        if (curfewStartLocal != null && curfewStartLocal.equals(curfewEndLocal)) {
            throw new IllegalArgumentException("As horas de início e fim do curfew não podem ser iguais.");
        }

        this.certificationCategory = certificationCategory.trim().toUpperCase();
        this.hourlySlotCapacity = hourlySlotCapacity;
        this.curfewStartLocal = curfewStartLocal;
        this.curfewEndLocal = curfewEndLocal;
    }

    public boolean isCertifiedFor(String requiredCategory) {
        if (requiredCategory == null || requiredCategory.isBlank()) {
            return false;
        }
        String airportCat = getCertificationCategory().trim().toUpperCase();
        String neededCat = requiredCategory.trim().toUpperCase();

        if (airportCat.equals(neededCat)) {
            return true;
        }
        if (CAT_HIERARCHY.containsKey(airportCat) && CAT_HIERARCHY.containsKey(neededCat)) {
            return CAT_HIERARCHY.get(airportCat) >= CAT_HIERARCHY.get(neededCat);
        }
        if (ICAO_CODE_HIERARCHY.containsKey(airportCat) && ICAO_CODE_HIERARCHY.containsKey(neededCat)) {
            return ICAO_CODE_HIERARCHY.get(airportCat) >= ICAO_CODE_HIERARCHY.get(neededCat);
        }
        return false;
    }

    public void updateContactInfo(ContactInfo contactInfo) {
        this.contactInfo = contactInfo;
    }

    public void updateOperatingHours(OperatingHours operatingHours) {
        this.operatingHours = operatingHours;
    }

    public void addFacility(Facility facility) {
        this.facilities.add(facility);
    }

    public void addImage(MediaImage image) {
        this.images.add(image);
    }

    public IataCode getIataCode() { return iataCode; }
    public String getName() { return name; }
    public String getCity() { return city; }
    public String getCountry() { return country; }
    public String getTimezone() { return timezone; }
    public String getStatus() { return status; }

    public String getCertificationCategory() {
        return certificationCategory != null ? certificationCategory : DEFAULT_CERTIFICATION_CATEGORY;
    }

    public Integer getHourlySlotCapacity() {
        return hourlySlotCapacity != null ? hourlySlotCapacity : DEFAULT_HOURLY_SLOT_CAPACITY;
    }

    public LocalTime getCurfewStartLocal() { return curfewStartLocal; }
    public LocalTime getCurfewEndLocal() { return curfewEndLocal; }

    public ContactInfo getContactInfo() { return contactInfo; }
    public OperatingHours getOperatingHours() { return operatingHours; }
    public List<Facility> getFacilities() { return facilities; }
    public List<MediaImage> getImages() { return images; }
}
