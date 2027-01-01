package org.checkerframework.afu.scenelib.io;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.checkerframework.afu.scenelib.Annotation;
import org.checkerframework.afu.scenelib.el.AScene;
import org.checkerframework.afu.scenelib.el.AnnotationDef;
import org.junit.Assert;
import org.junit.Test;
import org.plumelib.util.FileIOException;

/** Tests for {@link IndexFileParser}. */
public class IndexFileParserTest {

  /** JAIF text that defines the annotation {@code p.A}. */
  private static final String DEFINE_P_A = "package p:\nannotation @A:\n";

  /** JAIF text that defines the annotation {@code q.A}. */
  private static final String DEFINE_Q_A = "package q:\nannotation @A:\n";

  /** JAIF text that defines the annotation {@code A}, which is in the unnamed package. */
  private static final String DEFINE_A = "package:\nannotation @A:\n";

  /** Creates a new IndexFileParserTest. */
  public IndexFileParserTest() {}

  /**
   * The result of parsing a JAIF.
   *
   * @param defs the annotation definitions, as {@link IndexFileParser#parseString} returns them
   * @param scene the scene that the parser filled in
   * @param stderr what the parser wrote to standard error
   */
  private record ParseResult(Map<String, AnnotationDef> defs, AScene scene, String stderr) {}

  /**
   * Parses a JAIF.
   *
   * @param jaif the text of a JAIF
   * @return the result of parsing {@code jaif}
   * @throws IOException if {@code jaif} is malformed
   */
  private static ParseResult parse(String jaif) throws IOException {
    AScene scene = new AScene();
    ByteArrayOutputStream stderr = new ByteArrayOutputStream();
    PrintStream savedErr = System.err;
    Map<String, AnnotationDef> defs;
    try (PrintStream err = new PrintStream(stderr, true, StandardCharsets.UTF_8)) {
      System.setErr(err);
      defs = IndexFileParser.parseString(jaif, "IndexFileParserTest", scene);
    } finally {
      System.setErr(savedErr);
    }
    return new ParseResult(defs, scene, stderr.toString(StandardCharsets.UTF_8));
  }

  /**
   * Asserts that after some definitions, among them the definition of {@code A} in the unnamed
   * package, the parser issues no diagnostic and each use of an annotation by its full name refers
   * to the annotation with that name.
   *
   * @param definitions JAIF text that defines {@code A}, {@code p.A}, and possibly other
   *     annotations, each of them once
   * @throws IOException if {@code definitions} is malformed
   */
  private static void assertFullNamesResolve(String definitions) throws IOException {
    ParseResult result =
        parse(definitions + "package:\nclass C:\nfield unnamed: @A\nfield named: @p.A\n");
    Assert.assertEquals("", result.stderr());
    Assert.assertEquals("A", annotationNameOnField(result.scene(), "unnamed"));
    Assert.assertEquals("p.A", annotationNameOnField(result.scene(), "named"));
  }

  /**
   * Returns the name of the only annotation on a field of class {@code C}.
   *
   * @param scene a scene that contains class {@code C}
   * @param fieldName the name of a field of {@code C} that has exactly one annotation
   * @return the fully-qualified name of the annotation on the field
   */
  private static String annotationNameOnField(AScene scene, String fieldName) {
    Iterable<Annotation> annos =
        scene.classes.getVivify("C").fields.getVivify(fieldName).tlAnnotationsHere;
    return annos.iterator().next().def().name;
  }

  /**
   * Asserts that the parser rejects a use of the short name {@code A}.
   *
   * @param definitions JAIF text that makes the short name {@code A} ambiguous
   */
  private static void assertShortNameIsAmbiguous(String definitions) {
    FileIOException e =
        Assert.assertThrows(
            FileIOException.class, () -> parse(definitions + "package:\nclass C: @A\n"));
    Assert.assertTrue(e.toString(), e.toString().contains("No definition for annotation type A"));
  }

  /**
   * An annotation in the unnamed package can follow one whose short name is the same.
   *
   * @throws IOException if the JAIF is malformed
   */
  @Test
  public void unnamedPackageAfterNamedPackage() throws IOException {
    assertFullNamesResolve(DEFINE_P_A + DEFINE_A);
  }

  /**
   * An annotation in the unnamed package can precede one whose short name is the same.
   *
   * @throws IOException if the JAIF is malformed
   */
  @Test
  public void unnamedPackageBeforeNamedPackage() throws IOException {
    assertFullNamesResolve(DEFINE_A + DEFINE_P_A);
  }

  /**
   * An annotation in the unnamed package can appear at any position among several whose short name
   * is the same.
   *
   * @throws IOException if a JAIF is malformed
   */
  @Test
  public void unnamedPackageAmongTwoNamedPackages() throws IOException {
    assertFullNamesResolve(DEFINE_A + DEFINE_P_A + DEFINE_Q_A);
    assertFullNamesResolve(DEFINE_P_A + DEFINE_A + DEFINE_Q_A);
    assertFullNamesResolve(DEFINE_P_A + DEFINE_Q_A + DEFINE_A);
  }

  /**
   * A short name that belongs to exactly one annotation refers to that annotation.
   *
   * @throws IOException if the JAIF is malformed
   */
  @Test
  public void uniqueShortName() throws IOException {
    ParseResult result = parse(DEFINE_P_A + "package:\nclass C:\nfield f: @A\n");
    Assert.assertEquals("", result.stderr());
    Assert.assertEquals("p.A", annotationNameOnField(result.scene(), "f"));
  }

  /**
   * A short name that belongs to 2 or more annotations, all of them in named packages, is
   * ambiguous.
   *
   * @throws IOException if a JAIF is malformed
   */
  @Test
  public void ambiguousShortName() throws IOException {
    String two = DEFINE_P_A + DEFINE_Q_A;
    String three = two + "package r:\nannotation @A:\n";
    for (String definitions : new String[] {two, three}) {
      ParseResult result = parse(definitions);
      Assert.assertEquals("", result.stderr());
      Assert.assertTrue(result.defs().containsKey("A"));
      Assert.assertNull(result.defs().get("A"));
      Assert.assertEquals("p.A", result.defs().get("p.A").name);
      Assert.assertEquals("q.A", result.defs().get("q.A").name);
      assertShortNameIsAmbiguous(definitions);
    }
  }

  /**
   * The parser reports a second definition of the same annotation.
   *
   * @throws IOException if a JAIF is malformed
   */
  @Test
  public void duplicateDefinition() throws IOException {
    String messagePrefix = "Duplicate definition of annotation type ";
    Assert.assertEquals(
        messagePrefix + "p.A" + System.lineSeparator(), parse(DEFINE_P_A + DEFINE_P_A).stderr());
    Assert.assertEquals(
        messagePrefix + "A" + System.lineSeparator(), parse(DEFINE_A + DEFINE_A).stderr());
    Assert.assertEquals(
        messagePrefix + "A" + System.lineSeparator(),
        parse(DEFINE_A + DEFINE_P_A + DEFINE_A).stderr());
  }
}
