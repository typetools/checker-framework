// Test case for a generic method call for which unchecked conversion is necessary for
// applicability.  The return type of such a call is erased (JLS 15.12.2.6), so the call is
// compatible with any parameterization of `List`.

import java.util.List;

public class UncheckedConversionErasesReturnType {

  static <T extends List<String>> List<T> listOf(T t) {
    throw new AssertionError();
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  static void rawArgument(List raw) {
    List<Integer> list = listOf(raw);
  }
}
