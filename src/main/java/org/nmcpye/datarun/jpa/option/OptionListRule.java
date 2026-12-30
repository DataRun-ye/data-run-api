package org.nmcpye.datarun.jpa.option;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a save of an option set does to its options: from the options the set holds, live and removed, and the list
 * the request sends, the options the set holds after the save, in order, and the live ones the save removes. Nothing
 * here reads or writes the database.
 *
 * <ul>
 *   <li>Listing an option means live. A listed option is a stored one when it names that option's id, else its uid;
 *   anything else is new. Listing a removed option's id or uid restores it.</li>
 *   <li>Leaving a live option out removes it. A removed option left out stays removed.</li>
 *   <li>Each option takes its place in the list as its position, counted from 1.</li>
 *   <li>A stored option keeps its id, uid and code. Its description and properties keep their stored values unless
 *   the request names them: the phones' and the admin's copy of a set carries neither, so a save of that copy sends
 *   them as nothing.</li>
 * </ul>
 */
public final class OptionListRule {

    private OptionListRule() {
    }

    /** An option the set holds, live or {@code removed}. */
    public record Stored(String id, String uid, String code, String description, Map<String, Object> properties,
                         boolean removed) {
    }

    /**
     * An option as the request lists it. Its description and properties count only where the request names them
     * ({@code namesDescription}, {@code namesProperties}); a name sent as null counts as named.
     */
    public record Requested(String id, String uid, String code,
                            boolean namesDescription, String description,
                            boolean namesProperties, Map<String, Object> properties) {
    }

    /**
     * An option the set holds after the save, at {@code position} (its place in the list, from 1): the stored option
     * it is ({@code keeps}, none when it is new), its code, and its description and properties.
     */
    public record Placed(int position, Stored keeps, String code, String description,
                         Map<String, Object> properties) {
    }

    /** The save's outcome: the options the set holds after it, in order, and the live options it removes. */
    public record Result(List<Placed> options, List<Stored> removes) {
    }

    /**
     * @param stored    every option the set holds, live and removed; none for a new set
     * @param requested the request's list, in its order
     */
    public static Result apply(List<Stored> stored, List<Requested> requested) {
        Map<String, Stored> byId = new HashMap<>();
        Map<String, Stored> byUid = new HashMap<>();
        for (Stored option : stored) {
            byId.put(option.id(), option);
            byUid.put(option.uid(), option);
        }

        List<Placed> placed = new ArrayList<>();
        Set<String> listed = new HashSet<>();
        for (int index = 0; index < requested.size(); index++) {
            Requested option = requested.get(index);
            Stored keeps = match(option, byId, byUid);
            if (keeps != null) {
                listed.add(keeps.id());
            }
            String description = keeps != null && !option.namesDescription()
                ? keeps.description() : option.description();
            Map<String, Object> properties = keeps != null && !option.namesProperties()
                ? keeps.properties() : option.properties();
            placed.add(new Placed(index + 1, keeps, keeps != null ? keeps.code() : option.code(), description,
                properties));
        }

        List<Stored> removes = stored.stream()
            .filter(option -> !option.removed() && !listed.contains(option.id()))
            .toList();
        return new Result(List.copyOf(placed), removes);
    }

    /** The stored option the requested one names: by its id, else by its uid; none when it names neither. */
    private static Stored match(Requested option, Map<String, Stored> byId, Map<String, Stored> byUid) {
        if (option.id() != null && byId.containsKey(option.id())) {
            return byId.get(option.id());
        }
        return option.uid() != null ? byUid.get(option.uid()) : null;
    }
}
