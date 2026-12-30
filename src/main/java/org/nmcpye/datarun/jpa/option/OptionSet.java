package org.nmcpye.datarun.jpa.option;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.*;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Table;
import jakarta.persistence.OrderBy;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.*;
import org.hibernate.annotations.Cache;
import org.nmcpye.datarun.common.IdScheme;
import org.nmcpye.datarun.jpa.common.TranslatableIdentifiable;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * An OptionSet.
 *
 * @author Hamza Assada
 * @since 10/09/2024
 */
@Entity
@Table(name = "option_set")
@Cache(usage = CacheConcurrencyStrategy.READ_WRITE)
@Getter
@Setter
// A set is deleted by marking it (DefaultOptionSetService#delete), never removed; this keeps a removal from deleting
// its row.
@SQLDelete(sql = "UPDATE option_set SET deleted_at = coalesce(deleted_at, now()) WHERE id = ?")
@SuppressWarnings("common-java:DuplicatedBlocks")
public class OptionSet extends TranslatableIdentifiable {
    @Size(max = 11)
    @Column(name = "uid", length = 11, updatable = false, unique = true)
    protected String uid;

    /**
     * The unique code for this object.
     */
    @Column(name = "code", unique = true)
    protected String code;

    /**
     * The name of this object. Required and unique.
     */
    @Column(name = "name", nullable = false, unique = true)
    protected String name;

    /**
     * The live options, in their stored order: by position, then by id where two share one. An option removed from
     * the set keeps its row, marked by its {@code deleted_at}, and is never read here. Positions are read as values,
     * never as list indexes: a row written outside this entity can hold any position, none, or one another option
     * holds.
     *
     * <p>A save writes the listed options and nothing else ({@code PERSIST}, {@code MERGE}); the set's service removes
     * the ones the save leaves out, and deletes a set by marking it alone ({@code DefaultOptionSetService}), so its
     * options are as they were if it is saved again.
     */
    @OneToMany(mappedBy = "optionSet", cascade = {CascadeType.PERSIST, CascadeType.MERGE},
        fetch = FetchType.EAGER)
    @SQLRestriction("deleted_at IS NULL")
    @OrderBy("sortOrder ASC, id ASC")
    @Size(min = 1)
    @Cache(usage = CacheConcurrencyStrategy.READ_WRITE)
    private List<Option> options = new ArrayList<>();

    @Type(JsonType.class)
    @Column(name = "properties_map", columnDefinition = "jsonb")
    @JsonProperty
    protected Map<String, Object> properties;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    public boolean isDeleted() {
        return deletedAt != null;
    }

    public void setDeleted(boolean deleted) {
        this.deletedAt = deleted ? Instant.now() : null;

        if (this.options != null) {
            for (Option opt : this.options) {
                if (opt != null) {
                    opt.setDeleted(deleted);
                }
            }
        }
    }

    @JsonProperty(value = "options")
    @JsonSerialize(contentAs = TranslatableIdentifiable.class)
    public List<Option> getOptions() {
        return options;
    }

    /** The options, in this order: each takes its place in the list as its position, counted from 1. */
    @JsonSetter(contentNulls = Nulls.SKIP)
    public void setOptions(List<Option> options) {
        getOptions().clear();
        getOptions().addAll(options);
        placeOptions();
    }

    public void addOption(Option option) {
        this.options.add(option);
        placeOptions();
    }

    private void placeOptions() {
        for (int i = 0; i < options.size(); i++) {
            Option option = options.get(i);
            option.setOptionSet(this);
            option.setSortOrder(i + 1);
        }
    }

    @JsonIgnore
    public Set<String> getOptionCodesAsSet() {
        return options.stream().filter(Objects::nonNull).map(Option::getCode).collect(Collectors.toSet());
    }

    public Option getOptionByCode(String code) {
        for (Option option : options) {
            if (option != null && option.getCode().equals(code)) {
                return option;
            }
        }

        return null;
    }

    public Map<String, String> getOptionCodePropertyMap(IdScheme idScheme) {
        return options.stream().collect(Collectors.toMap(Option::getCode, o -> o.getPropertyValue(idScheme)));
    }

    public Option getOptionByUid(String uid) {
        for (Option option : options) {
            if (option != null && option.getUid().equals(uid)) {
                return option;
            }
        }

        return null;
    }
}
