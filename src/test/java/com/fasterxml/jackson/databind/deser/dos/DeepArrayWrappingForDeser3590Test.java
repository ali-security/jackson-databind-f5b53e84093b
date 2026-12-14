package com.fasterxml.jackson.databind.deser.dos;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Calendar;
import java.util.Date;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;

public class DeepArrayWrappingForDeser3590Test extends BaseMapTest
{
    enum ABC { A, B, C; }

    // 05-Sep-2022, tatu: Before fix, failed with 5000
    private final static int TOO_DEEP_NESTING = 12;

    // Exploit-scale nesting: without the fix this overflows the stack
    private final static int WAY_TOO_DEEP_NESTING = 9999;

    private final static int NOT_TOO_DEEP_NESTING = 5;

    private final ObjectMapper MAPPER = jsonMapperBuilder()
            .enable(DeserializationFeature.UNWRAP_SINGLE_VALUE_ARRAYS)
            .build();

    private final static String TOO_DEEP_DOC = _nestedDoc(TOO_DEEP_NESTING, "[ ", "] ", "123");

    private final static String WAY_TOO_DEEP_DOC = _nestedDoc(WAY_TOO_DEEP_NESTING, "[ ", "] ", "123");

    public void testArrayWrappingForBoolean() throws Exception
    {
        _testArrayWrappingFor(Boolean.class);
        _testArrayWrappingFor(Boolean.TYPE);
    }

    public void testArrayWrappingForByte() throws Exception
    {
        _testArrayWrappingFor(Byte.class);
        _testArrayWrappingFor(Byte.TYPE);
    }

    public void testArrayWrappingForShort() throws Exception
    {
        _testArrayWrappingFor(Short.class);
        _testArrayWrappingFor(Short.TYPE);
    }

    public void testArrayWrappingForInt() throws Exception
    {
        _testArrayWrappingFor(Integer.class);
        _testArrayWrappingFor(Integer.TYPE);
    }

    public void testArrayWrappingForLong() throws Exception
    {
        _testArrayWrappingFor(Long.class);
        _testArrayWrappingFor(Long.TYPE);
    }

    public void testArrayWrappingForFloat() throws Exception
    {
        _testArrayWrappingFor(Float.class);
        _testArrayWrappingFor(Float.TYPE);
    }

    public void testArrayWrappingForDouble() throws Exception
    {
        _testArrayWrappingFor(Double.class);
        _testArrayWrappingFor(Double.TYPE);
    }

    public void testArrayWrappingForDate() throws Exception
    {
        _testArrayWrappingFor(Date.class);
    }

    public void testArrayWrappingForPoint() throws Exception
    {
        try {
            MAPPER.readValue("[[[[[[{\"x\":[[[[[[[5]]]]]]],\"y\":[[[[[[[[[[[[[3]]]]]]]]]]]]]}]]]]]]", Point.class);
            fail("Should not pass");
        } catch (MismatchedInputException e) {
            verifyException(e, "Cannot deserialize");
            verifyException(e, "nested Arrays not allowed");
        }
    }

    public void testArrayWrappingForPointPass() throws Exception
    {
        try {
            MAPPER.readValue("[[[[[[{\"x\":[[[[[[[5]]]]]]],\"y\":[[[[[[[[[3]]]]]]]]]}]]]]]]", Point.class);
        } catch (MismatchedInputException e) {
            fail("Should not throw exception");
        }
    }

    // Exploit-scale documents: deep wrapping of scalar (wrapper and primitive) values
    public void testWayTooDeepArrayWrappingForScalars() throws Exception
    {
        final Class<?>[] types = new Class<?>[] {
            Boolean.class, Boolean.TYPE, Byte.class, Byte.TYPE,
            Short.class, Short.TYPE, Integer.class, Integer.TYPE,
            Long.class, Long.TYPE, Float.class, Float.TYPE,
            Double.class, Double.TYPE, Date.class,
            BigDecimal.class, String.class
        };
        for (Class<?> cls : types) {
            _testArrayWrappingFor(WAY_TOO_DEEP_DOC, cls);
        }
    }

    // Elements of primitive arrays go through `_parseXxxPrimitive()` unwrapping
    public void testArrayWrappingForPrimitiveArrayElements() throws Exception
    {
        final Class<?>[] types = new Class<?>[] {
            boolean[].class, byte[].class, short[].class, int[].class,
            long[].class, float[].class, double[].class
        };
        final String tooDeep = "[" + TOO_DEEP_DOC + "]";
        final String wayTooDeep = "[" + WAY_TOO_DEEP_DOC + "]";
        for (Class<?> cls : types) {
            _testArrayWrappingFor(tooDeep, cls);
            _testArrayWrappingFor(wayTooDeep, cls);
        }
    }

    // Other scalar deserializers that unwrap through `_deserializeFromArray()`,
    // `_parseDate()` or their own unwrapping loop
    public void testArrayWrappingForOtherScalars() throws Exception
    {
        final Class<?>[] types = new Class<?>[] {
            BigInteger.class, Number.class, Character.class, Character.TYPE,
            UUID.class, ABC.class, Calendar.class, AtomicBoolean.class,
            StackTraceElement.class
        };
        for (Class<?> cls : types) {
            _testArrayWrappingFor(TOO_DEEP_DOC, cls);
            _testArrayWrappingFor(WAY_TOO_DEEP_DOC, cls);
        }
    }

    public void testArrayWrappingForStackTraceElementPass() throws Exception
    {
        final String json = "{\"className\":\"Foo\",\"methodName\":\"bar\","
                +"\"fileName\":\"Foo.java\",\"lineNumber\":[[13]]}";
        StackTraceElement elem = MAPPER.readValue(
                _nestedDoc(NOT_TOO_DEEP_NESTING, "[", "]", json), StackTraceElement.class);
        assertEquals("Foo", elem.getClassName());
        assertEquals("bar", elem.getMethodName());
        assertEquals(13, elem.getLineNumber());
    }

    // Legitimate, moderate wrapping must keep working
    public void testArrayWrappingNotTooDeepPass() throws Exception
    {
        final String doc = _nestedDoc(NOT_TOO_DEEP_NESTING, "[ ", "] ", "123");
        assertEquals(Integer.valueOf(123), MAPPER.readValue(doc, Integer.class));
        assertEquals(Integer.valueOf(123), MAPPER.readValue(doc, Integer.TYPE));
        assertEquals(Long.valueOf(123L), MAPPER.readValue(doc, Long.TYPE));
        assertEquals(Double.valueOf(123.0), MAPPER.readValue(doc, Double.class));
        assertEquals(new Date(123L), MAPPER.readValue(doc, Date.class));

        int[] ints = MAPPER.readValue("[" + doc + ", 4]", int[].class);
        assertEquals(2, ints.length);
        assertEquals(123, ints[0]);
        assertEquals(4, ints[1]);

        double[] doubles = MAPPER.readValue("[" + doc + "]", double[].class);
        assertEquals(1, doubles.length);
        assertEquals(123.0, doubles[0], 0.0);

        boolean[] booleans = MAPPER.readValue("[" + _nestedDoc(NOT_TOO_DEEP_NESTING, "[", "]", "true")
                + "]", boolean[].class);
        assertEquals(1, booleans.length);
        assertTrue(booleans[0]);
    }

    private void _testArrayWrappingFor(Class<?> cls) throws Exception
    {
        _testArrayWrappingFor(TOO_DEEP_DOC, cls);
    }

    private void _testArrayWrappingFor(String doc, Class<?> cls) throws Exception
    {
        try {
            MAPPER.readValue(doc, cls);
            fail("Should not pass");
        } catch (MismatchedInputException e) {
            verifyException(e, "Cannot deserialize");
            verifyException(e, "nested Arrays not allowed");
        }
    }

    private static String _nestedDoc(int nesting, String open, String close, String content) {
        StringBuilder sb = new StringBuilder(nesting * (open.length() + close.length()));
        for (int i = 0; i < nesting; ++i) {
            sb.append(open);
            if ((i & 31) == 0) {
                sb.append("\n");
            }
        }
        sb.append("\n").append(content).append("\n");
        for (int i = 0; i < nesting; ++i) {
            sb.append(close);
            if ((i & 31) == 0) {
                sb.append("\n");
            }
        }
        return sb.toString();
    }

}
