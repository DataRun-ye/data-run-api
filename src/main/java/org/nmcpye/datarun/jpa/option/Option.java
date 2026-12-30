package org.nmcpye.datarun.jpa.option;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.Cache;
import org.hibernate.annotations.CacheConcurrencyStrategy;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.Type;
import org.nmcpye.datarun.jpa.common.JpaIdentifiableObject;
import org.nmcpye.datarun.jpa.common.TranslatableIdentifiable;

import java.time.Instant;
import java.util.Map;

/**
 * @author Hamza Assada
 * @since 30/06/2025
 */
@Entity
@Table(name = "option_value")
@Cache(usage = CacheConcurrencyStrategy.READ_WRITE)
@Getter
@Setter
@SQLDelete(sql = "UPDATE option_value SET deleted_at = now() WHERE id = ?")
public class Option extends TranslatableIdentifiable {
    @Size(max = 11)
    @Column(name = "uid", length = 11, updatable = false, unique = true)
    protected String uid;

    /**
     * The unique code for this object.
     */
    @Column(name = "code", nullable = false, updatable = false)
    private String code;

    /**
     * The name of this object. Required and unique.
     */
    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "description")
    @Setter(AccessLevel.NONE)
    private String description;

    /** Whether the request body named the description; see {@link #namesDescription()}. */
    @Transient
    @JsonIgnore
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean descriptionNamed;

    /** Whether the request body named the properties; see {@link #namesProperties()}. */
    @Transient
    @JsonIgnore
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean propertiesNamed;

    /** Its position in its set, which the set gives it ({@link OptionSet#setOptions}). */
    @Setter(value = AccessLevel.PACKAGE)
    @Column(name = "sort_order")
    private Integer sortOrder;

    @NotNull
    @ManyToOne
    @JoinColumn(name = "option_set_id", nullable = false, updatable = false)
    private OptionSet optionSet;

    @Type(JsonType.class)
    @Column(name = "properties_map", columnDefinition = "jsonb")
    @JsonProperty
    @Setter(AccessLevel.NONE)
    protected Map<String, Object> properties;

    /**
     * When the option was removed from its set; none while it is live. A request body never writes it: a save of the
     * set that leaves the option out sets it, and one that lists it clears it.
     */
    @Column(name = "deleted_at")
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private Instant deletedAt;

    @JsonProperty(value = "deleted", access = JsonProperty.Access.READ_ONLY)
    public boolean isDeleted() {
        return deletedAt != null;
    }

    public void setDescription(String description) {
        this.description = description;
        this.descriptionNamed = true;
    }

    public void setProperties(Map<String, Object> properties) {
        this.properties = properties;
        this.propertiesNamed = true;
    }

    /**
     * Whether the request body named this option's description, null included. The phones' and the admin's copy of
     * a set carries no description, so a save of that copy must keep the stored one ({@link OptionListRule}).
     */
    public boolean namesDescription() {
        return descriptionNamed;
    }

    /** Whether the request body named this option's properties, null included; as {@link #namesDescription()}. */
    public boolean namesProperties() {
        return propertiesNamed;
    }

    @JsonProperty
    @JsonSerialize(as = JpaIdentifiableObject.class)
    public OptionSet getOptionSet() {
        return optionSet;
    }
}
