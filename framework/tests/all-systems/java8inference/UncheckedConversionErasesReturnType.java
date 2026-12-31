// Test case for a generic method call for which unchecked conversion is necessary for
// applicability.  The return type of such a call is erased (JLS 15.12.2.6), so the call is
// compatible with any parameterization of `List`.

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

public class UncheckedConversionErasesReturnType {

  static <T extends List<String>> List<T> listOf(T t) {
    throw new AssertionError();
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  static void rawArgument(List raw) {
    List<Integer> list = listOf(raw);
  }

  // In the tests below, unchecked conversion is necessary for the nested call but not for the
  // enclosing call.  Only the return type of the nested call is erased.

  static <T extends List<String>> T same(T t) {
    return t;
  }

  static <A, R> List<R> map(A a, Function<A, R> f) {
    throw new AssertionError();
  }

  @SuppressWarnings("rawtypes")
  abstract static class RawComparable implements Comparable {
    void use() {}
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  static void nestedInMethodCall(List raw) {
    Arrays.asList(same(raw)).get(0).size();
  }

  @SuppressWarnings({
    "rawtypes",
    "unchecked",
    "optional" // the test is about type argument inference, not about good use of Optional
  })
  static void nestedInOptional(List raw) {
    Optional.of(same(raw)).get().size();
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  static void nestedInLambda(List raw) {
    map(raw, r -> same(r)).get(0).size();
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  static void nestedMethodReference(List raw) {
    map(raw, UncheckedConversionErasesReturnType::same).get(0).size();
  }

  @SuppressWarnings("unchecked")
  static void nestedRawComparable(List<RawComparable> list) {
    Arrays.asList(Collections.max(list)).get(0).use();
  }
}
