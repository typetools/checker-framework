// Test case for a generic method call for which unchecked conversion is necessary for
// applicability and whose argument violates the qualifier on a type variable's bound.  The return
// type of such a call is erased (JLS 15.12.2.6), so inference should report the qualifier mismatch
// rather than crash because `List<T>` is not compatible with `List<Integer>`.

import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class UncheckedConversionQualifierMismatch {

  static <T extends @NonNull List<String>> List<T> listOf(T t) {
    throw new AssertionError();
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  static void rawArgument(@Nullable List raw) {
    // :: error: [type.arguments.not.inferred]
    List<Integer> list = listOf(raw);
  }

  static <T extends List<String>> T same(T t) {
    return t;
  }

  static <S> List<@Nullable S> listOfNullable(S s) {
    throw new AssertionError();
  }

  // Unchecked conversion is necessary for the call to `same` but not for the call to
  // `listOfNullable`, so the return type of `listOfNullable` is not erased.
  @SuppressWarnings({"rawtypes", "unchecked"})
  static void nestedCall(List raw) {
    // :: error: [assignment]
    List<@NonNull List> list = listOfNullable(same(raw));
  }
}
