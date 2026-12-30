package org.checkerframework.afu.annotator.specification;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Set;
import org.checkerframework.afu.annotator.find.Insertion;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Tests for {@link IndexFileSpecification}. */
public class IndexFileSpecificationTest {

  /** JAIF text that defines the annotation {@code p.A}. */
  private static final String DEFINE_P_A = "package p:\nannotation @A:\n";

  /** JAIF text that defines the annotation {@code q.A}. */
  private static final String DEFINE_Q_A = "package q:\nannotation @A:\n";

  /** JAIF text that defines the annotation {@code A}, which is in the unnamed package. */
  private static final String DEFINE_A = "package:\nannotation @A:\n";

  /** The directory that holds the JAIF that a test parses. */
  @Rule public final TemporaryFolder tempFolder = new TemporaryFolder();

  /** Creates a new IndexFileSpecificationTest. */
  public IndexFileSpecificationTest() {}

  /**
   * Returns the short names that the annotator does not abbreviate annotations to.
   *
   * @param jaif the text of a JAIF
   * @return the value that parsing {@code jaif} passes to {@link Insertion#setAlwaysQualify}
   * @throws IOException if there is trouble writing or parsing the JAIF
   */
  private Set<String> alwaysQualify(String jaif) throws IOException {
    Path jaifFile = tempFolder.newFile().toPath();
    Files.writeString(jaifFile, jaif);
    Set<String> saved = Insertion.getAlwaysQualify();
    try {
      new IndexFileSpecification(jaifFile.toString()).parse();
      return Insertion.getAlwaysQualify();
    } finally {
      Insertion.setAlwaysQualify(saved);
    }
  }

  /**
   * The annotator can abbreviate {@code @p.A} to {@code @A} if no other annotation is named A.
   *
   * @throws IOException if there is trouble writing or parsing the JAIF
   */
  @Test
  public void uniqueShortName() throws IOException {
    Assert.assertEquals(Collections.emptySet(), alwaysQualify(DEFINE_P_A));
  }

  /**
   * The annotator does not abbreviate {@code @p.A} to {@code @A} if {@code q.A} exists.
   *
   * @throws IOException if there is trouble writing or parsing the JAIF
   */
  @Test
  public void twoNamedPackages() throws IOException {
    Assert.assertEquals(Collections.singleton("A"), alwaysQualify(DEFINE_P_A + DEFINE_Q_A));
  }

  /**
   * The annotator does not abbreviate {@code @p.A} to {@code @A} if the unnamed package contains an
   * annotation {@code A}, because {@code @A} would be ambiguous.
   *
   * @throws IOException if there is trouble writing or parsing a JAIF
   */
  @Test
  public void namedAndUnnamedPackages() throws IOException {
    Assert.assertEquals(Collections.singleton("A"), alwaysQualify(DEFINE_A + DEFINE_P_A));
    Assert.assertEquals(Collections.singleton("A"), alwaysQualify(DEFINE_P_A + DEFINE_A));
  }

  /**
   * The short name of an annotation is its name without its package. For a member annotation {@code
   * p.Outer$A}, that is {@code Outer$A}, which the annotator abbreviates the annotation to unless
   * another annotation, such as {@code q.Outer$A} or one in the unnamed package, has that short
   * name. The name {@code A} is not a short name of {@code p.Outer$A}.
   *
   * @throws IOException if there is trouble writing or parsing a JAIF
   */
  @Test
  public void memberAnnotation() throws IOException {
    String defineP = "package p:\nannotation @Outer$A:\n";
    String defineQ = "package q:\nannotation @Outer$A:\n";
    String defineUnnamed = "package:\nannotation @Outer$A:\n";
    Assert.assertEquals(Collections.emptySet(), alwaysQualify(defineP));
    Assert.assertEquals(Collections.emptySet(), alwaysQualify(defineUnnamed));
    Assert.assertEquals(Collections.singleton("Outer$A"), alwaysQualify(defineP + defineQ));
    Assert.assertEquals(Collections.singleton("Outer$A"), alwaysQualify(defineP + defineUnnamed));
    Assert.assertEquals(Collections.singleton("Outer$A"), alwaysQualify(defineUnnamed + defineP));
  }
}
