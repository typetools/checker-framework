// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// Test that a call of a static method is the same expression whatever its qualifier, so that a
// guard that empties the result of the call unrefines the aliases of the switch selector.

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.nonempty.qual.EnsuresNonEmpty;
import org.checkerframework.checker.nonempty.qual.NonEmpty;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class SwitchStaticGetterQualifier {

  static List<String> staticList = new ArrayList<>();

  @Pure
  static List<String> getList() {
    return staticList;
  }

  static class Sub extends SwitchStaticGetterQualifier {}

  static void requireNonEmpty(@NonEmpty List<?> l) {}

  @SideEffectsOnly("#1")
  static boolean clearOnly(List<?> l) {
    l.clear();
    return false;
  }

  @EnsuresNonEmpty("#1")
  @SideEffectsOnly("#1")
  static boolean ensureOnly(List<String> l) {
    l.add("");
    return false;
  }

  void subclassQualifier() {
    List<String> saved;
    switch (saved = Sub.getList()) {
      case List<String> first when ensureOnly(first) || clearOnly(Sub.getList()) -> {}
      // :: error: (argument)
      case List<String> last -> requireNonEmpty(saved);
    }
  }

  void differentQualifiers() {
    List<String> saved;
    switch (saved = getList()) {
      case List<String> first when ensureOnly(first) || clearOnly(Sub.getList()) -> {}
      // :: error: (argument)
      case List<String> last -> requireNonEmpty(saved);
    }
  }

  // The guard does not change the list that the switch tests.
  void otherList(List<String> other) {
    List<String> saved;
    switch (saved = Sub.getList()) {
      case List<String> first when ensureOnly(first) || clearOnly(other) -> {}
      case List<String> last -> requireNonEmpty(saved);
    }
  }
}
