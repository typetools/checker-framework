package org.checkerframework.framework.stub;

import java.util.Arrays;
import java.util.Collections;
import javax.lang.model.type.TypeKind;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.stub.IntelliJAnnotationParser.ParsedItemSignature;
import org.junit.Assert;
import org.junit.Test;

/** Unit tests for the string-manipulation routines of {@link IntelliJAnnotationParser}. */
public class IntelliJAnnotationParserTest {

  @Test
  public void testRemoveTypeArguments() {
    Assert.assertEquals(
        "java.util.List", IntelliJAnnotationParser.removeTypeArguments("java.util.List<T>"));
    Assert.assertEquals(
        "java.util.Map",
        IntelliJAnnotationParser.removeTypeArguments(
            "java.util.Map<java.lang.String,java.util.List<java.lang.Integer>>"));
    Assert.assertEquals(
        "p.Outer.Inner",
        IntelliJAnnotationParser.removeTypeArguments(
            "p.Outer<java.lang.String>.Inner<java.lang.Integer>"));
  }

  @Test
  public void testParseSignatureClass() {
    ParsedItemSignature parsed = IntelliJAnnotationParser.parseSignature("java.lang.String");
    Assert.assertTrue(parsed.isClass);
    Assert.assertFalse(parsed.isMalformed());
    Assert.assertEquals("java.lang.String", parsed.className);
  }

  @Test
  public void testParseSignatureField() {
    ParsedItemSignature parsed =
        IntelliJAnnotationParser.parseSignature(
            "java.lang.String java.util.Comparator CASE_INSENSITIVE_ORDER");
    Assert.assertTrue(parsed.isField);
    Assert.assertEquals("java.lang.String", parsed.className);
    Assert.assertEquals("CASE_INSENSITIVE_ORDER", parsed.memberName);
  }

  @Test
  public void testParseSignatureMethod() {
    ParsedItemSignature parsed =
        IntelliJAnnotationParser.parseSignature(
            "java.lang.String java.lang.String substring(int, int)");
    Assert.assertTrue(parsed.isMethodOrConstructor);
    Assert.assertFalse(parsed.isConstructor);
    Assert.assertEquals("substring", parsed.memberName);
    Assert.assertEquals(Arrays.asList("int", "int"), parsed.paramTypes);
    Assert.assertEquals(-1, parsed.paramIndex);
  }

  @Test
  public void testParseSignatureMethodParameter() {
    ParsedItemSignature parsed =
        IntelliJAnnotationParser.parseSignature(
            "java.lang.String java.lang.String concat(java.lang.String) 0");
    Assert.assertTrue(parsed.isMethodOrConstructor);
    Assert.assertEquals(0, parsed.paramIndex);
  }

  @Test
  public void testParseSignatureConstructor() {
    ParsedItemSignature parsed =
        IntelliJAnnotationParser.parseSignature("java.lang.String java.lang.String(byte[], int)");
    Assert.assertTrue(parsed.isConstructor);
    Assert.assertEquals("String", parsed.memberName);
    Assert.assertEquals(Arrays.asList("byte[]", "int"), parsed.paramTypes);
  }

  @Test
  public void testParseSignatureMalformed() {
    // The closing parenthesis has no matching opening parenthesis.
    ParsedItemSignature parsed =
        IntelliJAnnotationParser.parseSignature("java.lang.String substring int, int)");
    Assert.assertTrue(parsed.isMalformed());
  }

  @Test
  public void testParseSignatureEmptyParameterType() {
    // A trailing comma is not silently dropped, which would match concat(java.lang.String).
    Assert.assertTrue(
        IntelliJAnnotationParser.parseSignature(
                "java.lang.String java.lang.String concat(java.lang.String,)")
            .isMalformed());
    Assert.assertTrue(
        IntelliJAnnotationParser.parseSignature("java.lang.String java.lang.String(int,, int)")
            .isMalformed());
    Assert.assertTrue(
        IntelliJAnnotationParser.parseSignature("java.lang.String java.lang.String(,)")
            .isMalformed());
    Assert.assertEquals(
        Collections.emptyList(),
        IntelliJAnnotationParser.parseSignature("java.lang.String java.lang.String length()")
            .paramTypes);
  }

  /**
   * Parses an int literal.
   *
   * @param s the literal
   * @return the result of {@link IntelliJAnnotationParser#parseIntegralLiteral} for an int
   */
  private static @Nullable Long parseInt(String s) {
    return IntelliJAnnotationParser.parseIntegralLiteral(s, false);
  }

  /**
   * Parses a long literal.
   *
   * @param s the literal
   * @return the result of {@link IntelliJAnnotationParser#parseIntegralLiteral} for a long
   */
  private static @Nullable Long parseLong(String s) {
    return IntelliJAnnotationParser.parseIntegralLiteral(s, true);
  }

  @Test
  public void testParseIntegralLiteral() {
    Assert.assertEquals(Long.valueOf(10), parseInt("10"));
    Assert.assertEquals(Long.valueOf(8), parseInt("010"));
    Assert.assertEquals(Long.valueOf(0), parseInt("0"));
    Assert.assertEquals(Long.valueOf(16), parseInt("0x10"));
    Assert.assertEquals(Long.valueOf(16), parseLong("0x10L"));
    Assert.assertEquals(Long.valueOf(5), parseInt("0b101"));
    Assert.assertEquals(Long.valueOf(1000000), parseInt("1_000_000"));
    Assert.assertEquals(Long.valueOf(-3), parseInt("-3"));
    Assert.assertEquals(Long.valueOf(-1), parseInt("0xFFFFFFFF"));
    Assert.assertEquals(Long.valueOf(Integer.MIN_VALUE), parseInt("-2147483648"));
    Assert.assertEquals(Long.valueOf(Long.MIN_VALUE), parseLong("-9223372036854775808L"));
    Assert.assertEquals(Long.valueOf(-1), parseLong("0xFFFFFFFFFFFFFFFFL"));
  }

  @Test
  public void testParseIntegralLiteralMalformed() {
    Assert.assertNull(parseInt(""));
    Assert.assertNull(parseInt("09"));
    Assert.assertNull(parseInt("0x"));
    Assert.assertNull(parseInt("0x_1"));
    Assert.assertNull(parseInt("1_"));
    Assert.assertNull(parseInt("10L"));
    Assert.assertNull(parseInt("2147483648"));
    Assert.assertNull(parseInt("0x100000000"));
    Assert.assertNull(parseInt("--1"));
    Assert.assertNull(parseInt("1.5"));
    Assert.assertNull(parseLong("java.lang.Long.MIN_VALUE"));
  }

  @Test
  public void testParseSignatureBadParameterIndex() {
    // Only a parameter index may follow the parameter list.  A non-numeric or negative trailer
    // is not silently treated as naming the return type.
    Assert.assertTrue(
        IntelliJAnnotationParser.parseSignature(
                "java.lang.String java.lang.String concat(java.lang.String) bogus")
            .isMalformed());
    Assert.assertTrue(
        IntelliJAnnotationParser.parseSignature(
                "java.lang.String java.lang.String concat(java.lang.String) -1")
            .isMalformed());
    Assert.assertTrue(
        IntelliJAnnotationParser.parseSignature(
                "java.lang.String java.lang.String concat(java.lang.String) 0 1")
            .isMalformed());
  }

  @Test
  public void testParseChar() {
    Assert.assertEquals(Character.valueOf('a'), IntelliJAnnotationParser.parseChar("a"));
    Assert.assertEquals(Character.valueOf('\n'), IntelliJAnnotationParser.parseChar("\\n"));
    Assert.assertEquals(Character.valueOf('\''), IntelliJAnnotationParser.parseChar("\\'"));
    Assert.assertEquals(Character.valueOf('\\'), IntelliJAnnotationParser.parseChar("\\\\"));
    // stripQuotes has already interpreted the escape sequence in a quoted value such as '\\'.
    Assert.assertEquals(Character.valueOf('\\'), IntelliJAnnotationParser.parseChar("\\"));
    Assert.assertEquals(Character.valueOf(' '), IntelliJAnnotationParser.parseChar("\\s"));
    // Unicode escapes, which may contain more than one 'u'.
    Assert.assertEquals(Character.valueOf('A'), IntelliJAnnotationParser.parseChar("\\u0041"));
    Assert.assertEquals(Character.valueOf('A'), IntelliJAnnotationParser.parseChar("\\uuu0041"));
    // Octal escapes.
    Assert.assertEquals(Character.valueOf('\0'), IntelliJAnnotationParser.parseChar("\\0"));
    Assert.assertEquals(Character.valueOf('!'), IntelliJAnnotationParser.parseChar("\\041"));
    Assert.assertEquals(Character.valueOf('\u00ff'), IntelliJAnnotationParser.parseChar("\\377"));
  }

  @Test
  public void testParseCharMalformed() {
    // A value that is not a char literal is not silently treated as some char.
    Assert.assertNull(IntelliJAnnotationParser.parseChar(""));
    Assert.assertNull(IntelliJAnnotationParser.parseChar("ab"));
    // Not a Java escape sequence.
    Assert.assertNull(IntelliJAnnotationParser.parseChar("\\q"));
    // Malformed unicode escapes.
    Assert.assertNull(IntelliJAnnotationParser.parseChar("\\u"));
    Assert.assertNull(IntelliJAnnotationParser.parseChar("\\u041"));
    Assert.assertNull(IntelliJAnnotationParser.parseChar("\\u004g"));
    Assert.assertNull(IntelliJAnnotationParser.parseChar("\\u00041"));
    // Malformed octal escapes.
    Assert.assertNull(IntelliJAnnotationParser.parseChar("\\400"));
    Assert.assertNull(IntelliJAnnotationParser.parseChar("\\0000"));
    Assert.assertNull(IntelliJAnnotationParser.parseChar("\\08"));
  }

  @Test
  public void testStripQuotes() {
    Assert.assertEquals("abc", IntelliJAnnotationParser.stripQuotes("\"abc\""));
    Assert.assertEquals("abc", IntelliJAnnotationParser.stripQuotes("  \"abc\"  "));
    Assert.assertEquals("abc", IntelliJAnnotationParser.stripQuotes("'abc'"));
    Assert.assertEquals(
        "java.lang.String.class", IntelliJAnnotationParser.stripQuotes("java.lang.String.class"));
  }

  @Test
  public void testStripQuotesEscapes() {
    Assert.assertEquals("a\nb", IntelliJAnnotationParser.stripQuotes("\"a\\nb\""));
    Assert.assertEquals("a\tb", IntelliJAnnotationParser.stripQuotes("\"a\\tb\""));
    Assert.assertEquals("a\\b", IntelliJAnnotationParser.stripQuotes("\"a\\\\b\""));
    Assert.assertEquals("a\"b", IntelliJAnnotationParser.stripQuotes("\"a\\\"b\""));
    Assert.assertEquals("a'b", IntelliJAnnotationParser.stripQuotes("\"a\\'b\""));
    Assert.assertEquals("aAb", IntelliJAnnotationParser.stripQuotes("\"a\\u0041b\""));
    Assert.assertEquals("aAb", IntelliJAnnotationParser.stripQuotes("\"a\\uuu0041b\""));
    Assert.assertEquals("a\0b", IntelliJAnnotationParser.stripQuotes("\"a\\0b\""));
    Assert.assertEquals("a!b", IntelliJAnnotationParser.stripQuotes("\"a\\041b\""));
    // The escape sequence for a space, in a String value and in a char value.
    Assert.assertEquals("a b", IntelliJAnnotationParser.stripQuotes("\"a\\sb\""));
    Assert.assertEquals(" ", IntelliJAnnotationParser.stripQuotes("'\\s'"));
    Assert.assertEquals("a \\s", IntelliJAnnotationParser.stripQuotes("\"a\\s\\\\s\""));
    Assert.assertEquals("a\\ ", IntelliJAnnotationParser.stripQuotes("\"a\\\\\\s\""));
    Assert.assertEquals(" 1", IntelliJAnnotationParser.stripQuotes("\"\\s1\""));
    // A string that ends with a backslash.
    Assert.assertEquals("a\\", IntelliJAnnotationParser.stripQuotes("\"a\\\\\""));
    // An unterminated string literal is left alone.
    Assert.assertEquals("\"a\\\"", IntelliJAnnotationParser.stripQuotes("\"a\\\""));
  }

  @Test
  public void testParseBoolean() {
    Assert.assertEquals(Boolean.TRUE, IntelliJAnnotationParser.parseBoolean("true"));
    Assert.assertEquals(Boolean.TRUE, IntelliJAnnotationParser.parseBoolean("TRUE"));
    Assert.assertEquals(Boolean.FALSE, IntelliJAnnotationParser.parseBoolean("false"));
    // A string that is not a boolean literal is not silently treated as false.
    Assert.assertNull(IntelliJAnnotationParser.parseBoolean("ture"));
    Assert.assertNull(IntelliJAnnotationParser.parseBoolean("1"));
    Assert.assertNull(IntelliJAnnotationParser.parseBoolean("yes"));
    Assert.assertNull(IntelliJAnnotationParser.parseBoolean(""));
  }

  @Test
  public void testParseArrayLiteral() {
    Assert.assertEquals(Collections.emptyList(), IntelliJAnnotationParser.parseArrayLiteral("{}"));
    Assert.assertEquals(
        Arrays.asList("\"a\"", "\"b\""),
        IntelliJAnnotationParser.parseArrayLiteral("{\"a\", \"b\"}"));
    // A comma within a string literal does not separate array elements.
    Assert.assertEquals(
        Arrays.asList("\"a,b\"", "\"c\""),
        IntelliJAnnotationParser.parseArrayLiteral("{\"a,b\", \"c\"}"));
    // A single value need not be surrounded by braces.
    Assert.assertEquals(
        Arrays.asList("\"a\""), IntelliJAnnotationParser.parseArrayLiteral("\"a\""));
  }

  /**
   * Parses a literal of a primitive type.
   *
   * @param s the literal
   * @param kind the element type
   * @return the result of {@link IntelliJAnnotationParser#parsePrimitiveLiteral}
   */
  private static @Nullable Object parsePrimitive(String s, TypeKind kind) {
    return IntelliJAnnotationParser.parsePrimitiveLiteral(s, kind);
  }

  @Test
  public void testParsePrimitiveLiteralCharWidening() {
    // A character literal is widened to the element type.
    Assert.assertEquals(Long.valueOf(49), parsePrimitive("'1'", TypeKind.LONG));
    Assert.assertEquals(Integer.valueOf(65), parsePrimitive("'A'", TypeKind.INT));
    Assert.assertEquals(Character.valueOf('A'), parsePrimitive("'A'", TypeKind.CHAR));
    Assert.assertEquals(Integer.valueOf(10), parsePrimitive("'\\n'", TypeKind.INT));
    Assert.assertNull(parsePrimitive("'A'", TypeKind.BOOLEAN));
    Assert.assertNull(parsePrimitive("'\\u00ff'", TypeKind.BYTE));
  }

  @Test
  public void testParsePrimitiveLiteralIntToChar() {
    // An int literal is converted to char by value, not by spelling.
    Assert.assertEquals(Character.valueOf('A'), parsePrimitive("65", TypeKind.CHAR));
    Assert.assertEquals(Character.valueOf((char) 7), parsePrimitive("7", TypeKind.CHAR));
    Assert.assertEquals(Character.valueOf('7'), parsePrimitive("'7'", TypeKind.CHAR));
    Assert.assertNull(parsePrimitive("-1", TypeKind.CHAR));
    Assert.assertNull(parsePrimitive("65536", TypeKind.CHAR));
  }

  @Test
  public void testParsePrimitiveLiteralIntegralWidth() {
    // An unsuffixed integral literal has type int, even if the element type is long.
    Assert.assertEquals(Long.valueOf(-1), parsePrimitive("0xFFFFFFFF", TypeKind.LONG));
    Assert.assertEquals(Long.valueOf(0xFFFFFFFFL), parsePrimitive("0xFFFFFFFFL", TypeKind.LONG));
    Assert.assertNull(parsePrimitive("3000000000", TypeKind.LONG));
    Assert.assertEquals(Long.valueOf(3000000000L), parsePrimitive("3000000000L", TypeKind.LONG));
    Assert.assertEquals(Double.valueOf(-1.0), parsePrimitive("0xFFFFFFFF", TypeKind.DOUBLE));
    Assert.assertEquals(Float.valueOf(-1.0f), parsePrimitive("0xFFFFFFFF", TypeKind.FLOAT));
    Assert.assertNull(parsePrimitive("3000000000", TypeKind.DOUBLE));
  }

  @Test
  public void testParsePrimitiveLiteralFloatToDouble() {
    // A float literal is rounded to float before it is widened to double.
    Assert.assertEquals(Double.valueOf((double) 0.1f), parsePrimitive("0.1f", TypeKind.DOUBLE));
    Assert.assertEquals(Double.valueOf(0.1), parsePrimitive("0.1", TypeKind.DOUBLE));
    Assert.assertEquals(Float.valueOf(0.1f), parsePrimitive("0.1f", TypeKind.FLOAT));
    Assert.assertNull(parsePrimitive("0.1d", TypeKind.FLOAT));
  }

  @Test
  public void testParsePrimitiveLiteralFloatingGrammar() {
    // An unsuffixed floating-point literal has type double, which is not assignable to float.
    Assert.assertNull(parsePrimitive("0.1", TypeKind.FLOAT));
    // 09 is neither an integral literal nor a floating-point literal.
    Assert.assertNull(parsePrimitive("09", TypeKind.DOUBLE));
    Assert.assertEquals(Double.valueOf(9.0), parsePrimitive("09.0", TypeKind.DOUBLE));
    Assert.assertEquals(Float.valueOf(9.0f), parsePrimitive("09f", TypeKind.FLOAT));
    Assert.assertEquals(Double.valueOf(1.05), parsePrimitive("1_0.5e-1", TypeKind.DOUBLE));
    Assert.assertEquals(Double.valueOf(-2.0), parsePrimitive("-0x1p1", TypeKind.DOUBLE));
    Assert.assertNull(parsePrimitive("1_.0", TypeKind.DOUBLE));
    Assert.assertNull(parsePrimitive("1e", TypeKind.DOUBLE));
    Assert.assertNull(parsePrimitive("0x1.0", TypeKind.DOUBLE));
    Assert.assertNull(parsePrimitive("NaN", TypeKind.DOUBLE));
    Assert.assertNull(parsePrimitive("1e999", TypeKind.DOUBLE));
  }

  @Test
  public void testParsePrimitiveLiteralFloatingUnderflow() {
    // A nonzero literal that rounds to zero is rejected.
    Assert.assertNull(parsePrimitive("1e-50f", TypeKind.FLOAT));
    Assert.assertNull(parsePrimitive("1e-50f", TypeKind.DOUBLE));
    Assert.assertNull(parsePrimitive("1e-999", TypeKind.DOUBLE));
    Assert.assertNull(parsePrimitive("0x1p-9999", TypeKind.DOUBLE));
    // A zero literal is accepted, whatever its exponent.
    Assert.assertEquals(Double.valueOf(0.0), parsePrimitive("0e-999", TypeKind.DOUBLE));
    Assert.assertEquals(Double.valueOf(0.0), parsePrimitive("0.000", TypeKind.DOUBLE));
    Assert.assertEquals(Float.valueOf(0.0f), parsePrimitive("0x0p-9999f", TypeKind.FLOAT));
    // A subnormal literal is accepted.
    Assert.assertEquals(Float.valueOf(1e-45f), parsePrimitive("1e-45f", TypeKind.FLOAT));
    Assert.assertEquals(Double.valueOf(4.9e-324), parsePrimitive("4.9e-324", TypeKind.DOUBLE));
  }

  @Test
  public void testTranslateUnicodeEscapes() {
    Assert.assertEquals("abc", IntelliJAnnotationParser.translateUnicodeEscapes("abc"));
    Assert.assertEquals("A", IntelliJAnnotationParser.translateUnicodeEscapes("\\u0041"));
    Assert.assertEquals("A", IntelliJAnnotationParser.translateUnicodeEscapes("\\uuu0041"));
    // A translated backslash begins an ordinary escape sequence.
    Assert.assertEquals(
        "\"\\n\"", IntelliJAnnotationParser.translateUnicodeEscapes("\"\\u005cn\""));
    Assert.assertEquals("\n", IntelliJAnnotationParser.stripQuotes("\"\\n\""));
    // A translated backslash does not begin another Unicode escape.
    Assert.assertEquals(
        "\\u0041", IntelliJAnnotationParser.translateUnicodeEscapes("\\u005cu0041"));
    // An escaped backslash does not begin a Unicode escape.
    Assert.assertEquals("\\\\u0041", IntelliJAnnotationParser.translateUnicodeEscapes("\\\\u0041"));
    // A translated quotation mark delimits a string.
    Assert.assertEquals(
        "{\"a\", \"b\"}", IntelliJAnnotationParser.translateUnicodeEscapes("{\\u0022a\", \"b\"}"));
    Assert.assertNull(IntelliJAnnotationParser.translateUnicodeEscapes("\\u00"));
    Assert.assertNull(IntelliJAnnotationParser.translateUnicodeEscapes("\\u00g1"));
  }
}
