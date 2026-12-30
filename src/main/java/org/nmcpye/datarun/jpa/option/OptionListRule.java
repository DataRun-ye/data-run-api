package org.nmcpye.datarun.jpa.option;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * What a save of an option set does to its options: from the options the set holds, live and removed, and the list
 * the request sends, the options the set holds after the save, in order, and the live ones the save removes; or why
 * the save is refused. Nothing here reads or writes the database.
 *
 * <ul>
 *   <li>Listing an option means live. A listed option is a stored one when it names that option's id, else its uid;
 *   anything else is new. Listing a removed option's id or uid restores it.</li>
 *   <li>Leaving a live option out removes it. A removed option left out stays removed.</li>
 *   <li>Each option takes its place in the list as its position, counted from 1.</li>
 *   <li>A stored option keeps its id, uid and code. Its description and properties keep their stored values unless
 *   the request names them: the phones' and the admin's copy of a set carries neither, so a save of that copy sends
 *   them as nothing.</li>
 *   <li>A list the store cannot hold as sent is refused, with every problem named: the same option twice, two options
 *   with one code or one name (the store keeps codes and names unique among a set's live options), a stored option's
 *   code changed (a code never changes), a new option without a code, an option without a name, or an option of
 *   another set.</li>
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
    public record Requested(String id, String uid, String code, String name,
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

    /**
     * The save's outcome: the options the set holds after it, in order, and the live options it removes; or, when
     * {@code refusals} holds any problem, nothing placed and nothing removed.
     */
    public record Result(List<Placed> options, List<Stored> removes, List<String> refusals) {
        public boolean refused() {
            return !refusals.isEmpty();
        }
    }

    /**
     * @param stored        every option the set holds, live and removed; none for a new set
     * @param requested     the request's list, in its order
     * @param heldElsewhere the ids and uids, among the requested ones, that options of other sets hold
     */
    public static Result apply(List<Stored> stored, List<Requested> requested, Set<String> heldElsewhere) {
        Map<String, Stored> byId = new HashMap<>();
        Map<String, Stored> byUid = new HashMap<>();
        for (Stored option : stored) {
            byId.put(option.id(), option);
            byUid.put(option.uid(), option);
        }

        List<String> refusals = new ArrayList<>();
        List<Placed> placed = new ArrayList<>();
        Map<String, Integer> storedAt = new HashMap<>();
        Map<String, Integer> newAt = new HashMap<>();
        Map<String, Integer> codeAt = new HashMap<>();
        Map<String, Integer> nameAt = new HashMap<>();

        for (int index = 0; index < requested.size(); index++) {
            int position = index + 1;
            Requested option = requested.get(index);
            Stored keeps = match(option, byId, byUid);

            String code;
            if (keeps != null) {
                Integer earlier = storedAt.putIfAbsent(keeps.id(), position);
                if (earlier != null) {
                    refusals.add("options %d and %d are the same option `%s`".formatted(earlier, position,
                        keeps.uid()));
                    continue;
                }
                if (option.code() != null && !option.code().equals(keeps.code())) {
                    refusals.add(("option %d is option `%s`, whose code is `%s`: a code never changes, so list a "
                        + "new option for `%s`").formatted(position, keeps.uid(), keeps.code(), option.code()));
                }
                code = keeps.code();
            } else {
                String elsewhere = firstHeld(option, heldElsewhere);
                if (elsewhere != null) {
                    refusals.add("option %d names option `%s` of another option set".formatted(position, elsewhere));
                    continue;
                }
                String repeated = firstRepeated(option, newAt, position);
                if (repeated != null) {
                    refusals.add("options %d and %d are the same option `%s`".formatted(newAt.get(repeated), position,
                        repeated));
                    continue;
                }
                if (option.code() == null) {
                    refusals.add("option %d is new and has no code".formatted(position));
                }
                code = option.code();
            }

            if (option.name() == null) {
                refusals.add("option %d has no name".formatted(position));
            }
            sharedValue("code", code, position, codeAt, refusals);
            sharedValue("name", option.name(), position, nameAt, refusals);

            String description = keeps != null && !option.namesDescription()
                ? keeps.description() : option.description();
            Map<String, Object> properties = keeps != null && !option.namesProperties()
                ? keeps.properties() : option.properties();
            placed.add(new Placed(position, keeps, code, description, properties));
        }

        if (!refusals.isEmpty()) {
            return new Result(List.of(), List.of(), List.copyOf(refusals));
        }
        List<Stored> removes = stored.stream()
            .filter(option -> !option.removed() && !storedAt.containsKey(option.id()))
            .toList();
        return new Result(List.copyOf(placed), removes, List.of());
    }

    /** The stored option the requested one names: by its id, else by its uid; none when it names neither. */
    private static Stored match(Requested option, Map<String, Stored> byId, Map<String, Stored> byUid) {
        if (option.id() != null && byId.containsKey(option.id())) {
            return byId.get(option.id());
        }
        return option.uid() != null ? byUid.get(option.uid()) : null;
    }

    private static String firstHeld(Requested option, Set<String> heldElsewhere) {
        for (String identity : identities(option)) {
            if (heldElsewhere.contains(identity)) {
                return identity;
            }
        }
        return null;
    }

    /** The id or uid of a new option that an earlier new option of the list already gave; it records this one's. */
    private static String firstRepeated(Requested option, Map<String, Integer> newAt, int position) {
        for (String identity : identities(option)) {
            if (newAt.containsKey(identity)) {
                return identity;
            }
        }
        for (String identity : identities(option)) {
            newAt.put(identity, position);
        }
        return null;
    }

    /** The option's uid, then its id: a refusal names the one an admin reads. */
    private static List<String> identities(Requested option) {
        Set<String> identities = new HashSet<>();
        List<String> ordered = new ArrayList<>();
        for (String identity : new String[]{option.uid(), option.id()}) {
            if (identity != null && identities.add(identity)) {
                ordered.add(identity);
            }
        }
        return ordered;
    }

    private static void sharedValue(String what, String value, int position, Map<String, Integer> seenAt,
                                    List<String> refusals) {
        if (value == null) {
            return;
        }
        Integer earlier = seenAt.putIfAbsent(value, position);
        if (earlier != null && !Objects.equals(earlier, position)) {
            refusals.add("options %d and %d both hold %s `%s`".formatted(earlier, position, what, value));
        }
    }
}
