package org.checkerframework.checker.calledmethods.builder;

import java.util.Locale;
import javax.lang.model.type.TypeMirror;

/** A utility class of static methods used in supporting builder-generation frameworks. */
public final class BuilderFrameworkSupportUtils {
  /** This class is non-instantiable. */
  private BuilderFrameworkSupportUtils() {
    throw new Error("Do not instantiate");
  }

  /**
   * The prefix of the fully-qualified names of Guava's immutable collections, such as {@code
   * com.google.common.collect.ImmutableList}.
   */
  // Avoid changes to the string constant by ShadowJar relocate by using "start".toString() +
  // "rest".  The original string constant is "com.google.common.collect.Immutable".
  private static final String GUAVA_IMMUTABLE_PREFIX =
      "com.go".toString() + "ogle.common.collect.Immutable";

  /**
   * Returns true if the given type is one of the immutable collections defined in
   * com.google.common.collect.
   *
   * @param type a type
   * @return true if the type is a Guava immutable collection
   */
  public static boolean isGuavaImmutableType(TypeMirror type) {
    return type.toString().startsWith(GUAVA_IMMUTABLE_PREFIX);
  }

  /**
   * Capitalizes the first letter of the given string.
   *
   * @param prop a String
   * @return the same String, but with the first character capitalized
   */
  public static String capitalize(String prop) {
    return prop.substring(0, 1).toUpperCase(Locale.getDefault()) + prop.substring(1);
  }
}
