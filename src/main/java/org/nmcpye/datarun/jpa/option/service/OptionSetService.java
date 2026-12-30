package org.nmcpye.datarun.jpa.option.service;

import org.nmcpye.datarun.jpa.common.JpaIdentifiableObjectService;
import org.nmcpye.datarun.jpa.option.OptionListRule;
import org.nmcpye.datarun.jpa.option.OptionSet;
import org.springframework.dao.DataIntegrityViolationException;

import java.io.Serial;
import java.util.List;

/**
 * Service Interface for managing {@link OptionSet}.
 */
public interface OptionSetService
    extends JpaIdentifiableObjectService<OptionSet> {

    /**
     * A save of the set {@code setUid} refused, nothing of it stored: its option list breaks the rules the store
     * keeps for a set's options ({@link OptionListRule}), each problem named. It is a refusal of the store's rules, as
     * the database's own refusals are, so the web edge answers it where it answers those.
     */
    final class ListRefused extends DataIntegrityViolationException {
        @Serial
        private static final long serialVersionUID = 1L;

        private final String setUid;
        private final List<String> problems;

        public ListRefused(String setUid, List<String> problems) {
            super("Option set `%s` was not saved: %s".formatted(setUid, String.join("; ", problems)));
            this.setUid = setUid;
            this.problems = List.copyOf(problems);
        }

        public String setUid() {
            return setUid;
        }

        public List<String> problems() {
            return problems;
        }
    }
}
