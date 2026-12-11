package intellijannotationvalues;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;
import org.checkerframework.framework.testchecker.lib.IntellijConstantParent;
import org.checkerframework.framework.testchecker.lib.UncheckedByteCode;
import org.checkerframework.framework.testchecker.testaccumulation.qual.TestAccumulation;
import org.checkerframework.framework.testchecker.testaccumulation.qual.TestAccumulationPredicate;

/** An annotation with class-literal element values. */
@Target(ElementType.METHOD)
@interface ClassLiteralValues {
  Class<?> primitive();

  Class<?> noType();

  Class<?> array();
}

/** An enum whose constant names contain '$'. */
enum Mode {
  CASH,
  CASH$VALUE
}

/** A class that contains an enum. */
class Outer {
  /** A nested enum. */
  enum Inner {
    CONST
  }
}

/** An interface with a constant. */
interface Limits {
  String LIMIT = "limit";
}

/**
 * A class whose LIMIT member is {@link Limits#LIMIT}. It does not inherit the package-private
 * constant of its superclass, which is in another package.
 */
class Child extends IntellijConstantParent implements Limits {}

/** An annotation with enum-constant element values. */
@Target(ElementType.METHOD)
@interface EnumValues {
  Mode dollarName();

  Mode qualifiedDollarName();

  Outer.Inner nested();
}

/** An annotation with a constant-field element value. */
@Target(ElementType.METHOD)
@interface ConstantValue {
  String value();
}

/** Tests that annotation element values are read from an {@code annotations.xml} file. */
public class IntellijAnnotationValuesTest {

  void testArrayValue(String s) {
    @TestAccumulation({"alpha", "beta"}) String s1 = s.trim();
    @TestAccumulation({"alpha"}) String s2 = s.trim();
    // :: error: [assignment]
    @TestAccumulation({"gamma"}) String s3 = s.trim();
  }

  void testStringValue(String s) {
    @TestAccumulationPredicate("alpha") String s1 = s.strip();
    @TestAccumulation({"alpha"}) String s2 = s.strip();
    // :: error: [assignment]
    @TestAccumulation({"beta"}) String s3 = s.strip();
  }

  void testBoundedTypeVariable() {
    UncheckedByteCode<Object> lib = new UncheckedByteCode<>();
    @TestAccumulation({"bounded"}) CharSequence s1 = lib.<CharSequence>getI("");
    // :: error: [assignment]
    @TestAccumulation({"other"}) CharSequence s2 = lib.<CharSequence>getI("");
  }
}
