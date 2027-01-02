import org.checkerframework.checker.interning.qual.Interned;

// @below-java21-jdk-skip-test

// The CFG unboxes a switch selector of type Integer if the switch has no `case null` label.  The
// unboxed int is @Interned, but a binding variable of a type pattern holds the original Integer
// reference, which need not be interned.
public class SwitchUnboxedSelectorBinding {

  void takeInterned(@Interned Integer i) {}

  void notInterned(Integer i) {
    switch (i) {
      // :: error: [argument]
      case Integer j -> takeInterned(j);
    }
  }

  void notInternedWithDefault(Integer i) {
    switch (i) {
      // :: error: [argument]
      case Integer j when j > 0 -> takeInterned(j);
      default -> {}
    }
  }

  void interned(@Interned Integer i) {
    switch (i) {
      case Integer j -> takeInterned(j);
    }
  }

  void nullCase(Integer i) {
    switch (i) {
      case null -> {}
      // :: error: [argument]
      case Integer j -> takeInterned(j);
    }
  }
}
