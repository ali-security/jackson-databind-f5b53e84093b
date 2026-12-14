package com.fasterxml.jackson.databind.jsontype.vld;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.ObjectMapper.DefaultTyping;
import com.fasterxml.jackson.databind.cfg.MapperConfig;
import com.fasterxml.jackson.databind.exc.InvalidTypeIdException;
import com.fasterxml.jackson.databind.jsontype.BasicPolymorphicTypeValidator;
import com.fasterxml.jackson.databind.jsontype.PolymorphicTypeValidator;

import static org.junit.Assert.assertArrayEquals;

/**
 * [databind#5981] A validator rule that approves arrays regardless of their element
 * type must not approve arrays whose component type would itself be denied by the
 * configured sub-class allow-list.
 *<p>
 * NOTE: this version has no {@code BasicPolymorphicTypeValidator.Builder.allowIfSubTypeIsArray()};
 * rules that accept every array are expressed with constructs available here: a
 * sub-type name pattern matching all array class names (see {@link #ALL_ARRAYS}), or
 * {@code allowIfSubType(Object[].class)}.
 */
public class BasicPTVArrayComponentBypassTest extends BaseMapTest
{
    // Fully-qualified name of this test class -- works as a name-prefix matcher
    // for every nested helper (SafePayload, FakeGadget, ObjectWrapper) via their
    // "outer.Name$Nested" form. Used in testNamePrefixAllowsBothElementAndArray.
    private static final String OWN_CLASS_NAME_PREFIX =
            BasicPTVArrayComponentBypassTest.class.getName();

    // Matches class names of all Java arrays (like "[I", "[Lcom.example.Foo;"),
    // regardless of element type
    private static final Pattern ALL_ARRAYS = Pattern.compile("\\[.+");

    /**
     * Records every constructor invocation; lets the tests prove that an
     *  un-allow-listed type is not actually instantiated.
     */
    static final List<String> INSTANTIATIONS = new ArrayList<>();

    /**
     * Stand-in "unsafe" type. Completely benign in itself -- only side effect is
     * recording its own instantiation. {@code final} so default typing emits no
     * per-element type id, which is the configuration the bypass exploited.
     */
    static final class FakeGadget {
        public String cmd;
        public FakeGadget() {
            INSTANTIATIONS.add(FakeGadget.class.getName());
        }
    }

    /**
     * Type that IS in the allow-list, used to verify the positive path through
     * the unwrap-then-match fall-through.
     */
    static final class SafePayload {
        public int data;
        public SafePayload() { }
    }

    static final class ObjectWrapper {
        public Object value;
        protected ObjectWrapper() { }
    }

    /**
     * Abstract element type, never allow-listed (stand-in for {@code Base2534} of
     * later versions' {@code BasicPTVWithArraysTest}).
     */
    static abstract class AbstractElement { }

    /**
     * Custom validator that approves any array (and {@link SafePayload}), to verify
     * that element type validation does not depend on {@link BasicPolymorphicTypeValidator}.
     */
    static class ArrayAcceptingValidator extends PolymorphicTypeValidator.Base {
        private static final long serialVersionUID = 1L;

        @Override
        public Validity validateSubType(MapperConfig<?> config, JavaType baseType,
                JavaType subType) {
            if (subType.isArrayType() || subType.hasRawClass(SafePayload.class)) {
                return Validity.ALLOWED;
            }
            return Validity.INDETERMINATE;
        }
    }

    // For [databind#5981]: with the validator engaged (no allowIfBaseType escape
    // hatch into LaissezFaire), a direct FakeGadget value must be denied AND the
    // same FakeGadget wrapped as FakeGadget[] must also be denied -- the element
    // type must not bypass the allow-list just because it is wrapped in an array.
    public void testDirectGadgetAndGadgetArrayBothDenied() throws Exception
    {
        ObjectMapper mapper = mapperWithSafePayloadAndArrays();

        // (a) Direct FakeGadget: denied. Sanity check that the validator is actually
        // engaged with this configuration (i.e. not swapped out for LaissezFaire).
        final String classId = FakeGadget.class.getName();
        final String directJson = "{\"value\":[\"" + classId + "\",{\"cmd\":\"x\"}]}";
        INSTANTIATIONS.clear();
        try {
            mapper.readValue(directJson, ObjectWrapper.class);
            fail("Direct FakeGadget must be denied (no array, no SafePayload match)");
        } catch (InvalidTypeIdException e) {
            verifyException(e, classId);
        }
        assertEquals("FakeGadget must not be instantiated when its bare class is denied;"
                + " observed=" + INSTANTIATIONS,
                0, INSTANTIATIONS.size());

        // (b) FakeGadget wrapped as FakeGadget[]: pre-fix this slipped through,
        // because the array rule approved every array regardless of element type.
        // Post-fix the innermost element type is run through the same allow-list,
        // which denies FakeGadget.
        final String arrayId = "[L" + classId + ";";
        final String arrayJson = "{\"value\":[\"" + arrayId + "\",[{\"cmd\":\"x\"}]]}";
        INSTANTIATIONS.clear();
        try {
            mapper.readValue(arrayJson, ObjectWrapper.class);
            fail("FakeGadget[] must be denied because FakeGadget is not allow-listed");
        } catch (InvalidTypeIdException e) {
            verifyException(e, arrayId);
        }
        assertEquals("FakeGadget must not be instantiated when its array form is denied;"
                + " observed=" + INSTANTIATIONS,
                0, INSTANTIATIONS.size());
    }

    // For [databind#5981]: the unwrap must recurse for nested arrays so that
    // FakeGadget[][] is denied for the same reason FakeGadget[] is denied --
    // the innermost element is what matters.
    public void testNestedGadgetArrayAlsoDenied() throws Exception
    {
        ObjectMapper mapper = mapperWithSafePayloadAndArrays();

        final String classId = FakeGadget.class.getName();
        final String nestedArrayId = "[[L" + classId + ";";
        // FakeGadget[][] with a single inner FakeGadget[] containing one FakeGadget.
        // If the unwrap stopped at one level (e.g. FakeGadget[]), the outer match
        // would short-circuit ALLOWED; the recursive unwrap to FakeGadget is what
        // makes this denial correct.
        final String json = "{\"value\":[\"" + nestedArrayId + "\","
                + "[[{\"cmd\":\"x\"}]]]}";
        INSTANTIATIONS.clear();
        try {
            mapper.readValue(json, ObjectWrapper.class);
            fail("FakeGadget[][] must be denied: innermost element FakeGadget is not allow-listed");
        } catch (InvalidTypeIdException e) {
            verifyException(e, nestedArrayId);
        }
        assertEquals("FakeGadget must not be instantiated when its nested-array form is denied;"
                + " observed=" + INSTANTIATIONS,
                0, INSTANTIATIONS.size());
    }

    // For [databind#5981]: positive path. Confirms the unwrap-then-match fall-through
    // works for an allow-listed concrete component type -- SafePayload[] is approved
    // because its element type SafePayload matches the existing allow-list matcher.
    public void testAllowListedConcreteComponentArrayAccepted() throws Exception
    {
        ObjectMapper mapper = mapperWithSafePayloadAndArrays();

        final String arrayId = "[L" + SafePayload.class.getName() + ";";
        final String json = "{\"value\":[\"" + arrayId + "\",[{\"data\":42}]]}";

        ObjectWrapper out = mapper.readValue(json, ObjectWrapper.class);
        assertNotNull(out);
        assertNotNull(out.value);
        assertEquals(SafePayload[].class, out.value.getClass());
        SafePayload[] arr = (SafePayload[]) out.value;
        assertEquals(1, arr.length);
        assertEquals(42, arr[0].data);
    }

    // For [databind#5981]: primitive-element arrays are accepted via the primitive
    // exemption (no allow-list entry needed for {@code int}). Primitive arrays
    // cannot carry gadget chains, so this exemption is safe.
    public void testPrimitiveComponentArrayAccepted() throws Exception
    {
        ObjectMapper mapper = mapperWithSafePayloadAndArrays();

        // JVM internal name for int[] is "[I"
        final String json = "{\"value\":[\"[I\",[1,2,3]]}";
        ObjectWrapper out = mapper.readValue(json, ObjectWrapper.class);
        assertNotNull(out);
        assertEquals(int[].class, out.value.getClass());
        assertArrayEquals(new int[] { 1, 2, 3 }, (int[]) out.value);
    }

    // For [databind#5988]: name-prefix matchers must also apply to array element
    // types after unwrap: allowIfSubType("com.fasterxml.jackson...") (a name matcher)
    // allows SafePayload directly and must also allow SafePayload[].
    public void testNamePrefixAllowsBothElementAndArray() throws Exception
    {
        PolymorphicTypeValidator ptv = BasicPolymorphicTypeValidator.builder()
                // Name prefix matcher only -- no class matcher is registered.
                .allowIfSubType(OWN_CLASS_NAME_PREFIX)
                .allowIfSubType(ALL_ARRAYS)
                .build();
        ObjectMapper mapper = jsonMapperBuilder()
                .activateDefaultTyping(ptv, DefaultTyping.NON_FINAL)
                .build();

        final String arrayId = "[L" + SafePayload.class.getName() + ";";
        final String json = "{\"value\":[\"" + arrayId + "\",[{\"data\":42}]]}";

        ObjectWrapper out = mapper.readValue(json, ObjectWrapper.class);
        assertNotNull(out);
        assertEquals(SafePayload[].class, out.value.getClass());
        SafePayload[] arr = (SafePayload[]) out.value;
        assertEquals(1, arr.length);
        assertEquals(42, arr[0].data);
    }

    // For [databind#5988]: an array whose element type is NOT covered by the name
    // prefix must still be denied.
    public void testNamePrefixDeniesUnmatchedArrayElement() throws Exception
    {
        PolymorphicTypeValidator ptv = BasicPolymorphicTypeValidator.builder()
                // Name prefix that intentionally does NOT cover FakeGadget.
                .allowIfSubType("nonexistent.package.")
                .allowIfSubType(ALL_ARRAYS)
                .build();
        ObjectMapper mapper = jsonMapperBuilder()
                .activateDefaultTyping(ptv, DefaultTyping.NON_FINAL)
                .build();

        final String classId = FakeGadget.class.getName();
        final String arrayId = "[L" + classId + ";";
        final String json = "{\"value\":[\"" + arrayId + "\",[{\"cmd\":\"x\"}]]}";

        INSTANTIATIONS.clear();
        try {
            mapper.readValue(json, ObjectWrapper.class);
            fail("FakeGadget[] must be denied: FakeGadget is not covered by name prefix");
        } catch (InvalidTypeIdException e) {
            verifyException(e, arrayId);
        }
        assertEquals(0, INSTANTIATIONS.size());
    }

    // For [databind#5981]: sub-class rule `allowIfSubType(Object[].class)` matches every
    // array of non-primitive elements (array covariance): it must not approve FakeGadget[]
    // either, while still accepting arrays of allow-listed element types.
    public void testObjectArraySubTypeRuleDeniesGadgetArray() throws Exception
    {
        PolymorphicTypeValidator ptv = BasicPolymorphicTypeValidator.builder()
                .allowIfSubType(SafePayload.class)
                .allowIfSubType(Object[].class)
                .build();
        ObjectMapper mapper = jsonMapperBuilder()
                .activateDefaultTyping(ptv, DefaultTyping.NON_FINAL)
                .build();

        final String arrayId = "[L" + FakeGadget.class.getName() + ";";
        INSTANTIATIONS.clear();
        try {
            mapper.readValue("{\"value\":[\"" + arrayId + "\",[{\"cmd\":\"x\"}]]}",
                    ObjectWrapper.class);
            fail("FakeGadget[] must be denied because FakeGadget is not allow-listed");
        } catch (InvalidTypeIdException e) {
            verifyException(e, arrayId);
        }
        assertEquals(0, INSTANTIATIONS.size());

        final String safeArrayId = "[L" + SafePayload.class.getName() + ";";
        ObjectWrapper out = mapper.readValue("{\"value\":[\"" + safeArrayId + "\",[{\"data\":7}]]}",
                ObjectWrapper.class);
        assertEquals(SafePayload[].class, out.value.getClass());
        assertEquals(7, ((SafePayload[]) out.value)[0].data);
    }

    // For [databind#5981]: a custom validator that approves any array must not let
    // FakeGadget[] through either: element type is validated by the same validator.
    public void testCustomArrayAcceptingValidatorDeniesGadgetArray() throws Exception
    {
        ObjectMapper mapper = jsonMapperBuilder()
                .activateDefaultTyping(new ArrayAcceptingValidator(), DefaultTyping.NON_FINAL)
                .build();

        final String arrayId = "[L" + FakeGadget.class.getName() + ";";
        INSTANTIATIONS.clear();
        try {
            mapper.readValue("{\"value\":[\"" + arrayId + "\",[{\"cmd\":\"x\"}]]}",
                    ObjectWrapper.class);
            fail("FakeGadget[] must be denied because FakeGadget is not allow-listed");
        } catch (InvalidTypeIdException e) {
            verifyException(e, arrayId);
        }
        assertEquals(0, INSTANTIATIONS.size());

        final String safeArrayId = "[L" + SafePayload.class.getName() + ";";
        ObjectWrapper out = mapper.readValue("{\"value\":[\"" + safeArrayId + "\",[{\"data\":3}]]}",
                ObjectWrapper.class);
        assertEquals(SafePayload[].class, out.value.getClass());
        assertEquals(3, ((SafePayload[]) out.value)[0].data);
    }

    // For [databind#5981]: a rule that approves a specific array type (and not every
    // array) covers its element type, as does any rule accepting `Object` elements:
    // these keep working without allow-listing the element type separately.
    public void testSpecificallyApprovedArrayTypesAccepted() throws Exception
    {
        PolymorphicTypeValidator ptv = BasicPolymorphicTypeValidator.builder()
                .allowIfSubType(SafePayload[].class)
                .build();
        ObjectMapper mapper = jsonMapperBuilder()
                .activateDefaultTyping(ptv, DefaultTyping.NON_FINAL)
                .build();
        final String safeArrayId = "[L" + SafePayload.class.getName() + ";";
        ObjectWrapper out = mapper.readValue("{\"value\":[\"" + safeArrayId + "\",[{\"data\":5}]]}",
                ObjectWrapper.class);
        assertEquals(SafePayload[].class, out.value.getClass());
        assertEquals(5, ((SafePayload[]) out.value)[0].data);

        // and arrays of `Object` with natural (untyped) element values
        mapper = mapperWithSafePayloadAndArrays();
        ObjectWrapper input = new ObjectWrapper();
        input.value = new Object[] { "a", Integer.valueOf(3) };
        out = mapper.readValue(mapper.writeValueAsString(input), ObjectWrapper.class);
        assertEquals(Object[].class, out.value.getClass());
        assertArrayEquals(new Object[] { "a", Integer.valueOf(3) }, (Object[]) out.value);
    }

    // [CVE-2026-110879]: `Number` is not abstract-like wrt gadgets: accepted
    // without allow-listing (elements are scalars or have type ids of their own)
    // (NOTE: later versions test this with `allowIfSubTypeIsArray()`, which does not
    // exist here: a rule matching all array class names is used instead)
    public void testNumberArrayAccepted() throws Exception {
        ObjectMapper mapper = jsonMapperBuilder()
                .activateDefaultTyping(BasicPolymorphicTypeValidator.builder()
                        .allowIfSubType(ALL_ARRAYS)
                        .build(), DefaultTyping.NON_FINAL)
                .build();
        final Number[] input = new Number[] { 1, 2.5 };
        ObjectWrapper inputWrapper = new ObjectWrapper();
        inputWrapper.value = input;
        ObjectWrapper w = mapper.readValue(mapper.writeValueAsString(inputWrapper),
                ObjectWrapper.class);
        assertEquals(Number[].class, w.value.getClass());
        assertArrayEquals(input, (Number[]) w.value);

        // but not other abstract element types
        ObjectWrapper abstractWrapper = new ObjectWrapper();
        abstractWrapper.value = new AbstractElement[0];
        final String json = mapper.writeValueAsString(abstractWrapper);
        try {
            mapper.readValue(json, ObjectWrapper.class);
            fail("Should not pass");
        } catch (InvalidTypeIdException e) {
            verifyException(e, "$AbstractElement");
        }
    }

    private ObjectMapper mapperWithSafePayloadAndArrays() {
        PolymorphicTypeValidator ptv = BasicPolymorphicTypeValidator.builder()
                .allowIfSubType(SafePayload.class)
                .allowIfSubType(ALL_ARRAYS)
                .build();
        return jsonMapperBuilder()
                .activateDefaultTyping(ptv, DefaultTyping.NON_FINAL)
                .build();
    }
}
