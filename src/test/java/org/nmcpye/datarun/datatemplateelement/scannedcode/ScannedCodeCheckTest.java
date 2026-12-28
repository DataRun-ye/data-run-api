package org.nmcpye.datarun.datatemplateelement.scannedcode;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.datatemplateelement.FormDataElementConf;
import org.nmcpye.datarun.datatemplateelement.enumeration.ValueType;
import org.nmcpye.datarun.datatemplateelement.scannedcode.CodeProblem.Reason;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The upload's check of scanned codes: where in the form data it finds them, how it names where a refused one is, and
 * the field's settings. The shared test vectors cover the syntax and associations
 * ({@code docs/features/scanned-code/test-vectors.json}); the words checked here are the server's own. Codes are the
 * real labels' (docs/features/scanned-code/research/2026-12-28-gs1-engine-ffi-spike.md).
 */
class ScannedCodeCheckTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String NET = "(01)06973325391877(10)YE522545(11)251200(21)032561AD7";
    private static final String BALE = "(00)069733253918768274(02)06973325391877(10)YE522545(11)251200(37)50";
    private static final String SSCC = "(00)069733253918768274";
    private static final String CHECK_IT = "scan it again, or check the code typed from its label";

    @Test
    void codesTheFieldAcceptsPassInEveryRow() throws Exception {
        ScannedCodeCheck check = ScannedCodeCheck.forFields(List.of(rowField(null)));

        assertThat(check.firstRefusal(data("""
            {"transactions": [{"barcode": "%s"}, {"barcode": "%s"}, {"barcode": "%s"}]}""", NET, BALE, SSCC), null))
            .isEmpty();
    }

    @Test
    void aRefusalNamesTheFieldAndItsRow() throws Exception {
        ScannedCodeCheck check = ScannedCodeCheck.forFields(List.of(rowField(null)));

        Optional<ScannedCodeCheck.Refusal> refusal = check.firstRefusal(data("""
            {"transactions": [{"barcode": "%s"}, {"barcode": "(01)06973325391878(21)032561AD7"}]}""", NET), null);

        assertThat(refusal).hasValueSatisfying(refused -> {
            assertThat(refused.where()).isEqualTo("`barcode` (row 2 of `transactions`)");
            assertThat(refused.problem()).isEqualTo(new CodeProblem(Reason.CHECK_DIGIT,
                "the check digit of (01) is wrong: " + CHECK_IT));
        });
    }

    @Test
    void aFieldInNestedRowsIsNamedWithItsRowsFromTheInnermost() throws Exception {
        FormDataElementConf field = field("code", "deliveries.boxes.scCode00001", null);

        Optional<ScannedCodeCheck.Refusal> refusal = ScannedCodeCheck.forFields(List.of(field)).firstRefusal(data("""
            {"deliveries": [{"boxes": [{"code": "%s"}]}, {"boxes": [{"code": "%s"}, {"code": "]C1%s"}]}]}""",
            NET, SSCC, SSCC), null);

        assertThat(refusal.map(ScannedCodeCheck.Refusal::where))
            .contains("`code` (row 2 of `boxes`, row 2 of `deliveries`)");
    }

    @Test
    void aFieldOutsideAnyRepeatIsCheckedAndNamedAlone() throws Exception {
        FormDataElementConf field = field("delivery_code", "main.scCode00001", null);

        Optional<ScannedCodeCheck.Refusal> refusal = ScannedCodeCheck.forFields(List.of(field))
            .firstRefusal(data("{\"main\": {\"delivery_code\": \"\\u001d0106973325391877\"}}"), null);

        assertThat(refusal).hasValueSatisfying(refused -> {
            assertThat(refused.where()).isEqualTo("`delivery_code`");
            assertThat(refused.problem().reason()).isEqualTo(Reason.RAW_SCAN);
            assertThat(refused.problem().message()).isEqualTo("it is the code as the camera read it, as app versions "
                + "before the scanned-code release send it: update the app, then scan it again");
        });
    }

    @Test
    void anAbsentValueIsNotChecked() throws Exception {
        ScannedCodeCheck check = ScannedCodeCheck.forFields(List.of(rowField(null)));

        for (String formData : List.of("{}", "{\"transactions\": null}", "{\"transactions\": []}",
            "{\"transactions\": [{}]}", "{\"transactions\": [{\"barcode\": null}]}",
            "{\"transactions\": [{\"barcode\": \"\"}]}", "{\"transactions\": \"not rows\"}")) {
            assertThat(check.firstRefusal(JSON.readTree(formData), null)).as(formData).isEmpty();
        }
        assertThat(check.firstRefusal(null, null)).isEmpty();
    }

    @Test
    void aValueThatIsNotTextIsRefused() throws Exception {
        Optional<ScannedCodeCheck.Refusal> refusal = ScannedCodeCheck.forFields(List.of(rowField(null)))
            .firstRefusal(data("{\"transactions\": [{\"barcode\": 69733253918768274}]}"), null);

        assertThat(refusal.map(refused -> refused.problem().reason())).contains(Reason.NOT_TEXT);
    }

    @Test
    void onlyScannedCodeFieldsAreChecked() throws Exception {
        FormDataElementConf text = field("note", "transactions.scNote00001", null);
        text.setType(ValueType.Text);

        assertThat(ScannedCodeCheck.forFields(List.of(text))
            .firstRefusal(data("{\"transactions\": [{\"note\": \"]C1 not a code\"}]}"), null)).isEmpty();
    }

    @Test
    void aFieldTakesOnlyTheLevelsItAccepts() throws Exception {
        ScanSettings netsOnly = scan("{\"accepts\": [\"TRADE_ITEM\"]}");
        ScanSettings balesOnly = scan("{\"accepts\": [\"LOGISTIC_UNIT\"]}");

        assertThat(ScannedCodeCheck.problemOf(NET, netsOnly)).isEmpty();
        assertThat(ScannedCodeCheck.problemOf(BALE, netsOnly)).contains(new CodeProblem(Reason.LEVEL_NOT_ACCEPTED,
            "it names a logistic unit, by its SSCC (00), and this field takes trade items only"));
        assertThat(ScannedCodeCheck.problemOf(SSCC, balesOnly)).isEmpty();
        assertThat(ScannedCodeCheck.problemOf(NET, balesOnly)).contains(new CodeProblem(Reason.LEVEL_NOT_ACCEPTED,
            "it names a trade item, by its GTIN (01) and serial (21), and this field takes logistic units only"));
    }

    @Test
    void aFieldWithGtinsTakesOnlyTheirProductsAndAnSsccAlone() throws Exception {
        ScanSettings ours = scan("{\"gtins\": [\"06973325391877\"]}");
        ScanSettings another = scan("{\"gtins\": [\"06291041500213\"]}");

        assertThat(ScannedCodeCheck.problemOf(NET, ours)).isEmpty();
        assertThat(ScannedCodeCheck.problemOf(BALE, ours)).isEmpty();
        assertThat(ScannedCodeCheck.problemOf(NET, another)).contains(new CodeProblem(Reason.PRODUCT_NOT_ACCEPTED,
            "its product, GTIN 06973325391877, is not one this field takes"));
        assertThat(ScannedCodeCheck.problemOf(BALE, another).map(CodeProblem::reason))
            .contains(Reason.PRODUCT_NOT_ACCEPTED);
        assertThat(ScannedCodeCheck.problemOf(SSCC, another)).as("an SSCC alone names no product").isEmpty();
    }

    @Test
    void theFieldsSettingsComeFromItsScan() throws Exception {
        ScannedCodeCheck check = ScannedCodeCheck.forFields(List.of(rowField(scan("{\"accepts\": [\"TRADE_ITEM\"]}"))));

        assertThat(check.firstRefusal(data("{\"transactions\": [{\"barcode\": \"%s\"}]}", BALE), null)
            .map(refused -> refused.problem().reason())).contains(Reason.LEVEL_NOT_ACCEPTED);
    }

    /**
     * Only what is new is checked: a value the stored copy holds at the same field, in any row, is not checked again,
     * whatever row it is in now and whatever ids the rows have; a value it does not hold there is.
     */
    @Test
    void aValueTheStoredCopyHoldsAtTheSameFieldIsNotCheckedAgain() throws Exception {
        FormDataElementConf header = field("delivery_code", "scCode00002", null);
        ScannedCodeCheck check = ScannedCodeCheck.forFields(List.of(rowField(null), header));
        JsonNode stored = data("""
            {"delivery_code": "]C1old", "transactions": [{"_id": "row1", "barcode": "]C1first"},
             {"_id": "row2", "barcode": "%s"}]}""", NET);

        assertThat(check.firstRefusal(stored, stored)).as("re-sent unchanged").isEmpty();
        assertThat(check.firstRefusal(data("""
            {"delivery_code": "]C1old", "note": "edited", "transactions": [{"_id": "new2", "barcode": "%s"},
             {"_id": "new1", "barcode": "]C1first"}, {"_id": "row3", "barcode": "%s"}]}""", NET, SSCC), stored))
            .as("rows reordered and re-keyed, a valid code added").isEmpty();
        assertThat(check.firstRefusal(data("""
            {"delivery_code": "]C1old", "transactions": [{"_id": "row1", "barcode": "]C1first"},
             {"_id": "row3", "barcode": "]C1added"}]}"""), stored).map(ScannedCodeCheck.Refusal::where))
            .as("a raw code added").contains("`barcode` (row 2 of `transactions`)");
        assertThat(check.firstRefusal(data("""
            {"delivery_code": "]C1first", "transactions": [{"_id": "row1", "barcode": "]C1old"}]}"""), stored)
            .map(ScannedCodeCheck.Refusal::where)).as("a value held at another field is new at this one")
            .contains("`barcode` (row 1 of `transactions`)");
        assertThat(check.firstRefusal(stored, null).map(ScannedCodeCheck.Refusal::where))
            .as("a new submission is checked in full").contains("`barcode` (row 1 of `transactions`)");
    }

    /**
     * What the person reads for each problem of syntax and association, as GS1's engine finds it: what is wrong, then
     * what to do.
     */
    @Test
    void eachProblemSaysWhatIsWrongAndWhatToDo() {
        assertThat(words("0106973325391877")).isEqualTo("it is not written as element strings, (AI) and data, as "
            + "printed under the barcode: scan it again, or type it as printed");
        assertThat(words("(01)06973325391877(89)123")).isEqualTo("it holds (89), an AI that GS1's dictionary does "
            + "not hold: if the label prints it, tell your system administrator");
        assertThat(words("(01)06973325391877(" + "9".repeat(500) + ")1")).as("a long number quoted to 4 digits")
            .isEqualTo("it holds (9999…), an AI that GS1's dictionary does not hold: if the label prints it, tell "
                + "your system administrator");
        assertThat(words("(01)06973325391877(11)251200(10)YE522545(21)032561AD7")).as("typed as printed")
            .isEqualTo("(10) comes after (11): DataRun keeps a code with its AIs in order, as the app writes it from "
                + "the scanned-code release on: update the app, then scan or type it again");
        assertThat(words("(01)06973325391877(21)A(21)B")).isEqualTo("it holds (21) twice: " + CHECK_IT);
        assertThat(words("(01)0697332539187(21)A")).isEqualTo("(01) is too short: " + CHECK_IT);
        assertThat(words("(01)06973325391877(21)")).isEqualTo("(21) is empty: " + CHECK_IT);
        assertThat(words("(01)06973325391877(21)" + "A".repeat(95))).isEqualTo("(21) is too long: " + CHECK_IT);
        assertThat(words("(01)06973325391877(21)" + "A".repeat(9000))).as("longer than any label")
            .isEqualTo("the code is too long for one label: " + CHECK_IT);
        assertThat(words("(01)0697332539187X(21)A")).isEqualTo("(01) may hold digits only: " + CHECK_IT);
        assertThat(words("(01)06973325391877(10)YE 522545(21)A"))
            .isEqualTo("(10) holds a character it may not hold: " + CHECK_IT);
        assertThat(words("(01)06973325391877(10)Y\u00e9(21)A")).as("a character outside ASCII")
            .isEqualTo("(10) holds a character it may not hold: " + CHECK_IT);
        assertThat(words("(01)06973325391877(11)251300(21)A"))
            .isEqualTo("(11) is not a valid date or time: " + CHECK_IT);
        assertThat(words("(01)06973325391877(21)A(7003)2512312460")).as("hour 24")
            .isEqualTo("(7003) is not a valid date or time: " + CHECK_IT);
        assertThat(words("(01)06973325391877(21)A(422)000")).as("no country")
            .isEqualTo("(422) holds a value it may not hold: " + CHECK_IT);
        assertThat(words("(01)06973325391877(21)A(37)50")).isEqualTo("(01) and (37) cannot come in one code: scan "
            + "one label at a time");
        assertThat(words("(02)06973325391877(10)YE522545(11)251200(37)50")).isEqualTo("(37) comes only with (00): "
            + "scan the whole label, or type all of it");
        assertThat(words("(00)069733253918768274(10)YE522545")).isEqualTo("(10) comes only with (01) or (02) or (03) "
            + "or (8006) or (8026): scan the whole label, or type all of it");
        assertThat(words("(01)06973325391877(10)YE522545")).isEqualTo("it names no single thing: a code here needs "
            + "an SSCC (00), or a GTIN (01) with a serial (21)");
    }

    @Test
    void anEscapedBracketIsDataAndDayZeroIsTheMonthsLastDay() {
        assertThat(ScannedCodeCheck.problemOf("(01)06973325391877(10)YE\\(52)(11)251200(21)032561AD7", null))
            .isEmpty();
        assertThat(ScannedCodeCheck.problemOf("(01)06973325391877(17)240229(21)A", null)).isEmpty();
        assertThat(ScannedCodeCheck.problemOf("(01)06973325391877(17)250229(21)A", null).map(CodeProblem::reason))
            .contains(Reason.BAD_DATE);
        assertThat(ScannedCodeCheck.problemOf("(01)06973325391877(17)250431(21)A", null).map(CodeProblem::reason))
            .contains(Reason.BAD_DATE);
    }

    private static String words(String value) {
        return ScannedCodeCheck.problemOf(value, null).map(CodeProblem::message).orElse("accepted");
    }

    private static JsonNode data(String json, Object... values) throws Exception {
        return JSON.readTree(json.formatted(values));
    }

    private static ScanSettings scan(String json) throws Exception {
        return JSON.readValue(json, ScanSettings.class);
    }

    /** The receipt form's scanned field, in the repeated section {@code transactions}, as a processed version has it. */
    private static FormDataElementConf rowField(ScanSettings scan) {
        return field("barcode", "transactions.HUiJ4fqybHj", scan);
    }

    private static FormDataElementConf field(String name, String path, ScanSettings scan) {
        FormDataElementConf field = new FormDataElementConf();
        field.setId(path.substring(path.lastIndexOf('.') + 1));
        field.setName(name);
        field.setPath(path);
        field.setType(ValueType.ScannedCode);
        field.setScan(scan);
        return field;
    }
}
