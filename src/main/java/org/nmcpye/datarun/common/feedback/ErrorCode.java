package org.nmcpye.datarun.common.feedback;

import lombok.Getter;

@Getter
public enum ErrorCode {

    /* General */
    E1000("API query must be specified"),
    E1001("API query contains an illegal string"),
    E1002("API version is invalid"),
    E1003("Failed to update paths: `{0}`"),
    E1004("Failed to fulfill request, entity {0}:`{1}` not found"),

    /* Basic metadata */
    E1100("Data element not found or not accessible: `{0}`:`{1}`"),
    E1101("Form element `{0}`:`{1}` parent `{2}` not found in sections"),
    E1102("Reference element `{0}`:`{1}` must specify Reference type"),
    E1103("MetaDataSchema must be specified for Reference Type element: `{0}`:`{1}`"),
    E1104("Element `{0}`:`{1}` Specified MetaDataSchema `{0}` not found"),
    E1105("Form element `{0}` and its data element value types `{1}`:`{2}` not matching"),
    E1106("Property {0}:`{1}` not found"),

    E1107("Circular reference detected for parent: `{0}`:`{1}`"),
    E1108("Duplicate `{0}` IDs found: `{1}`:`{2}`"),
    E1109("Object {0}:`{1}` not found"),

    /* Form Template Validation */
    E1110("Referenced element '{0}' does not exist in the form template"),
    E1111("Form Validation Errors: `{0}`"),
    E1112("Activity or Team is not Active: {0}"),
    E1113("Not found Form template: {0}"),
    E1114("Not found Form template version: {0}"),
    E1115("Missing required scope: {0}"),
    E1116("{0} : Expected array for multi-value scope"),
    E1117("{0} : Expected single value"),
    E1118("{0} : Invalid reference {1} for {2}"),
    E1119("RequestBody is empty"),
    E1120("Inconsistent state: FormTemplate `{0}` have no Version in the system"),
    E1121("selected Choices {0} in multi select element do not exist"),
    E1122("element: `{0}`,`{1}` is not a Categorical complex reference type"),
    E1123("Reference-enabled assignment `{0}` cannot change scope or remove its Reference form"),
    // No apostrophes: ErrorMessage formats with MessageFormat, which drops a single quote.
    E1124("Assignment `{0}` has submissions or held uploads: its team, org unit and activity cannot change, and a "
        + "team, org unit or activity left out of the request counts as a change. To give the work to another team, "
        + "soft-delete this assignment and create one for that team; if that team had this org unit in this activity "
        + "before, restore its deleted assignment instead: a deleted assignment keeps its team, org unit and "
        + "activity, so a new one for the same three is refused"),
    E1125("Assignment `{0}` was not saved: another assignment, live or soft-deleted, already has this {2}, and the "
        + "unique rule `{1}` allows only one. To use a soft-deleted one again, restore it instead"),
    E1126("Option set `{0}` was not saved: {1}"),
    E1199("System configuration Error: `{0}`"),

    /* Query */
    E2000("Query parameters cannot be null"),
    E2001("At least one data element must be specified"),

    E2014("Unable to parse filter `{0}`"),
    E2016("Invalid Query Format"),
    E2017("Unable to parse order param: `{0}`"),
    E2018("Value for `{0}` must be `{1}` "),
    E2019("Unsupported FilterExpression: {0}"),

    E2034("Filter not supported: `{0}`"),
    E2035("Operator not supported: `{0}`"),
    E2050("Query parsing error: `{0}`"),
    E2060("Deep paging over submissions is not supported: a page holds at most 1,000 submissions and starts within "
        + "the first 10,000, and an admin's list is always paged"),

    /* Security */
    E3000("No currentUser available"),
    E3001("User `{0}` is not allowed to update object `{1}`"),
    E3002("User `{0}` is not allowed to delete object `{1}`"),
    E3003("User `{0}` is not allowed to create objects of type {1}"),
    E3004("User `{0}` is not allowed to access objects of type {1}"),
    E3005("You are not allowed to access {}"),
    E3006("Team `{0}` is not available"),

    /* Data Submission Validation */
    E4110("Submission validation Error: {0}"),
    // E4111, E4112, E4113, E4115 and E4116 are reserved: do not reuse them. The server no longer raises them, but
    // installed apps 6.0.0 to 6.1.2 still show a fixed text for each (rejected, form missing, team missing, form
    // version conflict, submission not found; data-run-mobile lib/commons/errors_management/
    // d_error_localization.dart:85-90), so a new meaning would reach users under the old text. E2015 (an unparsable
    // sort, which 6.5.4 refused and 6.5.5 no longer reads) is reserved too: no installed app maps it, but the admin's
    // tool, which this repository has not seen, may.
    E4114("your user is not part of the team {0} that created the submission: {1}"),
    E4117("Submission `{0}` contains an invalid Reference value at `{1}`"),
    E4118("Submission `{0}` repeats Reference `{1}` at `{2}`"),
    E4119("Reference `{0}` is not available in the assignment organization unit"),
    E4120("Unknown Reference `{0}` requires a valid definition"),
    E4121("Submission `{0}` includes unused Reference definition `{1}`"),
    E4122("You may not submit form `{0}` for assignment `{1}`"),
    E4123("Submission `{0}` is a `{1}` record; it cannot be sent as another form"),
    E4124("You may not change submission `{0}`: it is not in an assignment and form you may submit"),
    E4125("You may not delete submission `{0}`"),
    E4126("You may not change submission `{0}`: another user made it"),
    // Installed apps show it as the server sends it (6.1.2 has no text of its own for it), so it is plain words for
    // the person holding the phone, with no uid.
    E4127("This record was already received. Your change was not saved. Ask your supervisor to correct it."),
    // E4128 and E4129: the two upload item answers that carried no code before 6.5.13, so phones could only know them
    // by their words. Their texts are those words, E4129's last ones aside. App 6.1.3 reads the words only when no
    // code leads them (data-run-mobile d_error_localization.dart, _codelessServerMessage): it needs the codes mapped.
    E4128("Form version {0} of form {1} is not on the server"),
    // An item that failed for a reason the server did not mean (SubmissionUploads.UNEXPECTED_FAILURE). Never raised:
    // the failure's own message can quote SQL or submitted values.
    E4129("Server error: this submission was not saved. Send it again later; if it keeps failing, tell your system "
        + "administrator."),
    // An upload item holding a scanned code its field does not accept (ScannedCodeCheck): {0} names the field, with its
    // row when it repeats, and {1} says what is wrong and what to do. Of the code, it quotes at most an AI number or the
    // product GTIN.
    E4130("The code in {0} is not accepted: {1}"),

    /* Users */
    E6201("User account not found"),
    E6202("Username is already taken");

    private final String message;

    ErrorCode(String message) {
        this.message = message;
    }

}
