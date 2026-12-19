import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// Every value of a type variable whose bound is String is a String, which is immutable.  A call
// that side-effects the object that a field of such a type holds cannot modify that object, and it
// does not reassign the field.
public class SideEffectsOnlyStringBoundedSlot {

  static class Holder<T extends String> {
    @Nullable T label;
  }

  static class StringHolder {
    @Nullable String label;
  }

  @SideEffectsOnly("#1")
  static Object echo(@Nullable Object o, Object known) {
    return known;
  }

  void stringSlot(StringHolder h, Object known) {
    if (h.label == echo(h.label, known)) {
      h.label.toString();
    }
  }

  <T extends String> void stringBoundedSlot(Holder<T> h, Object known) {
    if (h.label == echo(h.label, known)) {
      h.label.toString();
    }
  }
}
