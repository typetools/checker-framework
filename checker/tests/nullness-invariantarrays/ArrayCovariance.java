// Test case for PR #8071: with -AinvariantArrays, Java array covariance must
// still hold; only the qualifiers are invariant. See
// https://github.com/typetools/checker-framework/pull/8071

import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class ArrayCovariance {

  static class Box<T> {}

  void testUnannotatedCovariance(String[] strings) {
    Object[] objects = strings;
  }

  void testSameQualifierCovariance(@NonNull String[] strings) {
    @NonNull Object[] objects = strings;
  }

  void testNestedCovariance(String[][] strings) {
    Object[][] objects = strings;
  }

  void testQualifierMismatch(@Nullable String[] strings) {
    // :: error: [assignment]
    @NonNull Object[] objects = strings;
  }

  void testSameJavaTypeQualifierMismatch(@Nullable String[] strings) {
    // :: error: [assignment]
    @NonNull String[] result = strings;
  }

  void testInvariantTypeArguments(Box<@Nullable String>[] boxes) {
    // :: error: [assignment]
    Box<@NonNull String>[] result = boxes;
  }
}
