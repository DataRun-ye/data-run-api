package org.nmcpye.datarun.jpa.option;

import org.springframework.http.HttpStatus;
import org.springframework.web.ErrorResponseException;
import tech.jhipster.web.rest.errors.ProblemDetailWithCause.ProblemDetailWithCauseBuilder;

import java.io.Serial;
import java.util.List;
import java.util.stream.Collectors;

/**
 * A delete of an option set that live forms use, refused: 409, its detail naming the set and every such form. The
 * detail is the answer's own, so it is never replaced by a generic one.
 */
public class OptionSetInUseException extends ErrorResponseException {

    @Serial
    private static final long serialVersionUID = 1L;

    /** A form by its uid and name. */
    public record Form(String uid, String name) {
    }

    public OptionSetInUseException(String setUid, List<Form> forms) {
        super(HttpStatus.CONFLICT, ProblemDetailWithCauseBuilder.instance()
            .withStatus(HttpStatus.CONFLICT.value())
            .withTitle(HttpStatus.CONFLICT.getReasonPhrase())
            .withDetail(detail(setUid, forms))
            .build(), null);
    }

    static String detail(String setUid, List<Form> forms) {
        return ("Option set `%s` was not deleted: live forms use it in one of their versions, and phones read every "
            + "version: %s. Delete those forms first, or keep the set.").formatted(setUid,
            forms.stream().map(form -> "`%s` (%s)".formatted(form.uid(), form.name()))
                .collect(Collectors.joining(", ")));
    }
}
