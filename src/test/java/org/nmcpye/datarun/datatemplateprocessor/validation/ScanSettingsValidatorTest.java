package org.nmcpye.datarun.datatemplateprocessor.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.datatemplateelement.FormDataElementConf;
import org.nmcpye.datarun.datatemplateelement.FormSectionConf;
import org.nmcpye.datarun.datatemplateelement.enumeration.ValueType;
import org.nmcpye.datarun.datatemplateelement.scannedcode.ScanSettings;
import org.nmcpye.datarun.datatemplateprocessor.validation.validators.FormValidationError;
import org.nmcpye.datarun.datatemplateprocessor.validation.validators.ScanSettingsError;
import org.nmcpye.datarun.datatemplateprocessor.validation.validators.TemplateValidationResult;
import org.nmcpye.datarun.jpa.datatemplate.dto.DataTemplateInstanceDto;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The publish check of scan settings, on a processed version shaped as the ITN receipt form: a header, and a repeated
 * section {@code transactions} holding the scanned field, a quantity and the entry method. Names are invented; so are
 * the option sets an entry method's SelectOne may name: one with options coded {@code SCANNED} and {@code TYPED}
 * (and another), one with {@code SCANNED} alone.
 */
class ScanSettingsValidatorTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Map<String, Set<String>> OPTION_SETS = Map.of(
        "scOsEntry01", Set.of("SCANNED", "TYPED", "OTHER"),
        "scOsHalf001", Set.of("SCANNED", "typed"));
    private final ScanSettingsValidator validator =
        new ScanSettingsValidator(optionSet -> OPTION_SETS.getOrDefault(optionSet, Set.of()));

    @Test
    void settingsThatNameTheRowsFieldsAndRealGtinsPass() throws Exception {
        TemplateValidationResult result = validator.validate(form(scan("""
            {"accepts": ["LOGISTIC_UNIT", "TRADE_ITEM"],
             "levelLabels": {"LOGISTIC_UNIT": {"ar": "بندل", "en": "Bale"}, "TRADE_ITEM": {"ar": "ناموسية"}},
             "gtins": ["06973325391877"], "fills": {"count": "quantity", "entryMethod": "entry_method"},
             "expectedCount": "expected"}""")));

        assertThat(result.isValid()).as(result.toString()).isTrue();
    }

    @Test
    void emptyOrAbsentSettingsPass() throws Exception {
        assertThat(validator.validate(form(scan("{}"))).isValid()).isTrue();
        assertThat(validator.validate(form(null)).isValid()).isTrue();
    }

    /** An empty list says nothing a field can accept, as an empty gtins does: refused, to be left out instead. */
    @Test
    void anEmptyAcceptsIsRefused() throws Exception {
        assertThat(problems(form(scan("{\"accepts\": []}"))))
            .containsExactly("barcode: accepts is empty: leave it out to accept both levels");
    }

    @Test
    void settingsOnAnotherTypeOfFieldAreRefused() throws Exception {
        DataTemplateInstanceDto form = form(null);
        field(form, "quantity").setScan(scan("{}"));

        assertThat(problems(form)).containsExactly(
            "quantity: scan settings are for a ScannedCode field; this field is IntegerZeroOrPositive");
    }

    @Test
    void anUnknownLevelIsRefusedByName() throws Exception {
        assertThat(problems(form(scan("{\"accepts\": [\"TRADE_ITEM\", \"BALE\"]}")))).containsExactly(
            "barcode: accepts holds `BALE`, which is no level: the levels are LOGISTIC_UNIT and TRADE_ITEM");
    }

    @Test
    void anyLevelMayHaveWordsWhenAcceptsIsLeftOut() throws Exception {
        assertThat(validator.validate(form(scan("""
            {"levelLabels": {"LOGISTIC_UNIT": {"ar": "بندل"}, "TRADE_ITEM": {"ar": "ناموسية"}}}"""))).isValid())
            .isTrue();
    }

    @Test
    void levelLabelsForNoLevelOrALevelLeftOutOrWithoutWordsAreRefused() throws Exception {
        assertThat(problems(form(scan("""
            {"accepts": ["LOGISTIC_UNIT"],
             "levelLabels": {"TRADE_ITEM": {"ar": "ناموسية"}, "BALE": {"ar": "بالة"},
                             "LOGISTIC_UNIT": {"ar": " ", "": "Bale"}}}"""))))
            .containsExactly(
                "barcode: levelLabels names TRADE_ITEM, which accepts leaves out: label only the levels the field "
                    + "accepts",
                "barcode: levelLabels names `BALE`, which is no level: the levels are LOGISTIC_UNIT and TRADE_ITEM",
                "barcode: levelLabels.LOGISTIC_UNIT has an empty text for `ar`: give the word, or leave the locale out",
                "barcode: levelLabels.LOGISTIC_UNIT has a text without a locale: key each text by its locale, such as "
                    + "ar or en");
        assertThat(problems(form(scan("{\"levelLabels\": {}}")))).containsExactly(
            "barcode: levelLabels is empty: leave it out to use the app's own words");
        assertThat(problems(form(scan("{\"levelLabels\": {\"TRADE_ITEM\": {}, \"LOGISTIC_UNIT\": null}}"))))
            .containsExactly(
                "barcode: levelLabels.TRADE_ITEM has no text: give one word per locale, or leave the level out",
                "barcode: levelLabels.LOGISTIC_UNIT has no text: give one word per locale, or leave the level out");
    }

    @Test
    void aMalformedGtinOrAWrongCheckDigitIsRefused() throws Exception {
        assertThat(problems(form(scan("{\"gtins\": [\"76402178\", \"0697332539187X\", \"06973325391878\"]}"))))
            .containsExactly(
                "barcode: gtins holds `76402178`, which is not a GTIN: a GTIN here has 14 digits",
                "barcode: gtins holds `0697332539187X`, which is not a GTIN: a GTIN here has 14 digits",
                "barcode: gtins holds `06973325391878`, whose check digit is wrong: it should be 7");
        assertThat(problems(form(scan("{\"gtins\": []}")))).containsExactly(
            "barcode: gtins is empty: leave it out to accept any product");
    }

    @Test
    void aKeyTheSettingsDoNotHaveIsRefusedByName() throws Exception {
        assertThat(problems(form(scan("{\"gtin\": [\"06973325391877\"], \"fills\": {\"quantity\": \"quantity\"}}"))))
            .containsExactly(
                "barcode: scan has no setting `gtin`: its settings are accepts, levelLabels, gtins, fills and "
                    + "expectedCount",
                "barcode: fills has no setting `quantity`: its settings are count and entryMethod");
    }

    @Test
    void aFillsTargetThatIsNoFieldIsRefused() throws Exception {
        assertThat(problems(form(scan("{\"fills\": {\"count\": \"qty\", \"entryMethod\": \"\"}}")))).containsExactly(
            "barcode: fills.count names `qty`, which is no field of this form",
            "barcode: fills.entryMethod is empty: name a field of the scanned field's repeat scope, or leave it out");
    }

    @Test
    void aFillsTargetOutsideTheScannedFieldsRowsIsRefused() throws Exception {
        assertThat(problems(form(scan("{\"fills\": {\"count\": \"expected\", \"entryMethod\": \"note\"}}"))))
            .containsExactly(
                "barcode: fills.count names `expected`, which is outside any repeated section: a fill writes beside "
                    + "the scanned field, in the rows of `transactions`",
                "barcode: fills.entryMethod names `note`, which is outside any repeated section: a fill writes beside "
                    + "the scanned field, in the rows of `transactions`");
    }

    /**
     * A scanned field outside any repeat fills the record: any field outside every repeat, at the top of the form, in
     * its own section or in another, plain one.
     */
    @Test
    void aScannedFieldOutsideAnyRepeatFillsAnyFieldOutsideEveryRepeat() throws Exception {
        DataTemplateInstanceDto form = form(null);
        form.getSections().add(section("delivery", "main", false));
        form.getFields().add(field("delivered", "delivery", ValueType.IntegerPositive));
        FormDataElementConf header = scanned("header_code", "main");
        header.setScan(scan("""
            {"accepts": ["LOGISTIC_UNIT"], "fills": {"count": "delivered", "entryMethod": "note"}}"""));
        form.getFields().add(header);
        FormDataElementConf top = scanned("top_code", null);
        top.setScan(scan("{\"fills\": {\"count\": \"top_count\", \"entryMethod\": \"note\"}}"));
        form.getFields().add(top);
        form.getFields().add(field("top_count", null, ValueType.IntegerZeroOrPositive));

        assertThat(validator.validate(form).isValid()).as(validator.validate(form).toString()).isTrue();
    }

    @Test
    void aFillsTargetInARepeatIsRefusedForAScannedFieldOutsideIt() throws Exception {
        DataTemplateInstanceDto form = form(null);
        FormDataElementConf header = scanned("header_code", "main");
        header.setScan(scan("{\"fills\": {\"count\": \"quantity\"}}"));
        form.getFields().add(header);

        assertThat(problems(form)).containsExactly(
            "header_code: fills.count names `quantity`, which is in the rows of `transactions`: a fill writes beside "
                + "the scanned field, outside any repeated section");
    }

    /** A plain group inside the row is the row's: a fill writes there, into the row the scan fills. */
    @Test
    void aFillsTargetInAPlainGroupInsideTheRowPasses() throws Exception {
        DataTemplateInstanceDto form = form(scan("{\"fills\": {\"count\": \"nested_quantity\"}}"));
        form.getSections().add(section("details", "transactions", false));
        form.getFields().add(field("nested_quantity", "details", ValueType.IntegerZeroOrPositive));

        assertThat(problems(form)).isEmpty();
    }

    /** Rows inside the row are other rows: a fill cannot pick one, so it is refused. */
    @Test
    void aFillsTargetInARepeatNestedInTheRowIsRefused() throws Exception {
        DataTemplateInstanceDto form = form(scan("{\"fills\": {\"count\": \"box_quantity\"}}"));
        form.getSections().add(section("details", "transactions", false));
        form.getSections().add(section("boxes", "details", true));
        form.getFields().add(field("box_quantity", "boxes", ValueType.IntegerZeroOrPositive));

        assertThat(problems(form)).containsExactly(
            "barcode: fills.count names `box_quantity`, which is in the rows of `boxes`: a fill writes beside the "
                + "scanned field, in the rows of `transactions`");
    }

    @Test
    void aFillsTargetOfTheWrongTypeIsRefused() throws Exception {
        assertThat(problems(form(scan("{\"fills\": {\"count\": \"entry_method\", \"entryMethod\": \"quantity\"}}"))))
            .containsExactly(
                "barcode: fills.count names `entry_method`, whose type is Text: count needs a number field that can "
                    + "hold a count (IntegerPositive, IntegerZeroOrPositive)",
                "barcode: fills.entryMethod names `quantity`, whose type is IntegerZeroOrPositive: entryMethod needs "
                    + "a Text field, or a SelectOne field whose options are coded SCANNED and TYPED");
    }

    /** A two-value choice: as a SelectOne, its options coded as the entry methods, other options left alone. */
    @Test
    void theEntryMethodMayGoToASelectOneWhoseOptionsAreCodedScannedAndTyped() throws Exception {
        DataTemplateInstanceDto form = form(scan("{\"fills\": {\"entryMethod\": \"entry_method\"}}"));
        field(form, "entry_method").setType(ValueType.SelectOne);
        field(form, "entry_method").setOptionSet("scOsEntry01");

        assertThat(problems(form)).isEmpty();
    }

    @Test
    void aSelectOneWithoutAnOptionForEachEntryMethodIsRefused() throws Exception {
        DataTemplateInstanceDto half = form(scan("{\"fills\": {\"entryMethod\": \"entry_method\"}}"));
        field(half, "entry_method").setType(ValueType.SelectOne);
        field(half, "entry_method").setOptionSet("scOsHalf001");
        DataTemplateInstanceDto none = form(scan("{\"fills\": {\"entryMethod\": \"entry_method\"}}"));
        field(none, "entry_method").setType(ValueType.SelectOne);
        field(none, "entry_method").setOptionSet("scOsNone001");
        DataTemplateInstanceDto bare = form(scan("{\"fills\": {\"entryMethod\": \"entry_method\"}}"));
        field(bare, "entry_method").setType(ValueType.SelectOne);

        assertThat(problems(half)).containsExactly("barcode: fills.entryMethod names `entry_method`, whose option set "
            + "`scOsHalf001` has no option coded TYPED: entryMethod writes SCANNED or TYPED, so its options need those "
            + "codes");
        assertThat(problems(none)).containsExactly("barcode: fills.entryMethod names `entry_method`, whose option set "
            + "`scOsNone001` has no option coded SCANNED or TYPED: entryMethod writes SCANNED or TYPED, so its options "
            + "need those codes");
        assertThat(problems(bare)).containsExactly("barcode: fills.entryMethod names `entry_method`, a SelectOne field "
            + "without an option set: entryMethod writes SCANNED or TYPED, so its options need those codes");
    }

    /** The record's expected count, as a waybill gives it, in the header: the scanned field's rows may count to it. */
    @Test
    void anExpectedCountInANumberFieldOutsideEveryRepeatPasses() throws Exception {
        assertThat(problems(form(scan("{\"expectedCount\": \"expected\"}")))).isEmpty();
    }

    @Test
    void anExpectedCountThatIsEmptyNoFieldInARepeatOrNotACountIsRefused() throws Exception {
        assertThat(problems(form(scan("{\"expectedCount\": \" \"}")))).containsExactly("barcode: expectedCount is "
            + "empty: name a number field that can hold a count (IntegerPositive, IntegerZeroOrPositive) outside "
            + "every repeated section, or leave it out");
        assertThat(problems(form(scan("{\"expectedCount\": \"waybill\"}")))).containsExactly(
            "barcode: expectedCount names `waybill`, which is no field of this form");
        assertThat(problems(form(scan("{\"expectedCount\": \"quantity\"}")))).containsExactly("barcode: "
            + "expectedCount names `quantity`, which is in the rows of `transactions`: the expected count is the "
            + "record's, in a number field that can hold a count (IntegerPositive, IntegerZeroOrPositive) outside "
            + "every repeated section");
        assertThat(problems(form(scan("{\"expectedCount\": \"note\"}")))).containsExactly("barcode: expectedCount "
            + "names `note`, whose type is Text: expectedCount needs a number field that can hold a count "
            + "(IntegerPositive, IntegerZeroOrPositive) outside every repeated section");
    }

    /** A SelectMulti holds a list, not one code: refused for its type. */
    @Test
    void aSelectMultiIsRefusedForTheEntryMethod() throws Exception {
        DataTemplateInstanceDto form = form(scan("{\"fills\": {\"entryMethod\": \"entry_method\"}}"));
        field(form, "entry_method").setType(ValueType.SelectMulti);
        field(form, "entry_method").setOptionSet("scOsEntry01");

        assertThat(problems(form)).containsExactly("barcode: fills.entryMethod names `entry_method`, whose type is "
            + "SelectMulti: entryMethod needs a Text field, or a SelectOne field whose options are coded SCANNED and "
            + "TYPED");
    }

    /**
     * A count is a whole number, never negative: a counted quantity and an expected count go only to a type that holds
     * nothing else. {@code Number} holds fractions, and it and {@code Integer} hold negatives.
     */
    @Test
    void aCountGoesOnlyToAWholeNumberThatIsNeverNegative() throws Exception {
        for (ValueType type : List.of(ValueType.IntegerPositive, ValueType.IntegerZeroOrPositive)) {
            DataTemplateInstanceDto form = form(scan(
                "{\"fills\": {\"count\": \"quantity\"}, \"expectedCount\": \"expected\"}"));
            field(form, "quantity").setType(type);
            field(form, "expected").setType(type);
            assertThat(problems(form)).as(type.name()).isEmpty();
        }
        for (ValueType type : List.of(ValueType.Number, ValueType.Integer, ValueType.IntegerNegative,
            ValueType.Percentage, ValueType.UnitInterval)) {
            DataTemplateInstanceDto form = form(scan(
                "{\"fills\": {\"count\": \"quantity\"}, \"expectedCount\": \"expected\"}"));
            field(form, "quantity").setType(type);
            field(form, "expected").setType(type);

            assertThat(problems(form)).as(type.name()).containsExactly(
                ("barcode: fills.count names `quantity`, whose type is %s: count needs a number field that can hold "
                    + "a count (IntegerPositive, IntegerZeroOrPositive)").formatted(type),
                ("barcode: expectedCount names `expected`, whose type is %s: expectedCount needs a number field that "
                    + "can hold a count (IntegerPositive, IntegerZeroOrPositive) outside every repeated section")
                    .formatted(type));
        }
    }

    @Test
    void storedSettingsKeepWhatWasSentAndDropUnknownKeys() throws Exception {
        String sent = """
            {"accepts":["TRADE_ITEM"],"levelLabels":{"TRADE_ITEM":{"ar":"ناموسية"}},"gtins":["06973325391877"],\
            "fills":{"count":"quantity","later":1},"unique":"x"}""";

        ScanSettings read = new ObjectMapper().findAndRegisterModules().readValue(sent, ScanSettings.class);

        assertThat(read.unknownSettings()).containsExactly("unique");
        assertThat(read.getFills().unknownSettings()).containsExactly("later");
        assertThat(JSON.writeValueAsString(read))
            .isEqualTo("{\"accepts\":[\"TRADE_ITEM\"],\"levelLabels\":{\"TRADE_ITEM\":{\"ar\":\"ناموسية\"}},"
                + "\"gtins\":[\"06973325391877\"],\"fills\":{\"count\":\"quantity\"}}");
    }

    private List<String> problems(DataTemplateInstanceDto form) {
        TemplateValidationResult result = validator.validate(form);
        List<String> problems = new ArrayList<>();
        for (Object error : result.getErrors()) {
            FormValidationError formError = (FormValidationError) error;
            assertThat(formError.contextType()).isEqualTo("scan");
            problems.add(formError.sourceElement() + ": "
                + ((ScanSettingsError) formError.elementValidationError()).message());
        }
        return problems;
    }

    private static ScanSettings scan(String json) throws Exception {
        return JSON.readValue(json, ScanSettings.class);
    }

    /** A processed receipt form: the header {@code main}, and the row {@code transactions}. */
    private static DataTemplateInstanceDto form(ScanSettings barcodeScan) {
        List<FormSectionConf> sections = new ArrayList<>(List.of(
            section("main", null, false),
            section("transactions", "main", true)));
        FormDataElementConf barcode = scanned("barcode", "transactions");
        barcode.setScan(barcodeScan);
        List<FormDataElementConf> fields = new ArrayList<>(List.of(
            field("expected", "main", ValueType.IntegerPositive),
            field("note", "main", ValueType.Text),
            barcode,
            field("quantity", "transactions", ValueType.IntegerZeroOrPositive),
            field("entry_method", "transactions", ValueType.Text)));
        return new DataTemplateInstanceDto("scForm00001", null, null, "receipt", null, null, null, fields, sections);
    }

    private static FormDataElementConf scanned(String name, String parent) {
        return field(name, parent, ValueType.ScannedCode);
    }

    private static FormDataElementConf field(String name, String parent, ValueType type) {
        FormDataElementConf field = new FormDataElementConf();
        field.setId(("sc" + name + "00000000000").substring(0, 11));
        field.setName(name);
        field.setParent(parent);
        field.setType(type);
        return field;
    }

    private static FormDataElementConf field(DataTemplateInstanceDto form, String name) {
        return form.getFields().stream().filter(f -> name.equals(f.getName())).findFirst().orElseThrow();
    }

    private static FormSectionConf section(String name, String parent, boolean repeatable) {
        FormSectionConf section = new FormSectionConf();
        section.setName(name);
        section.setParent(parent);
        section.setRepeatable(repeatable);
        return section;
    }
}
