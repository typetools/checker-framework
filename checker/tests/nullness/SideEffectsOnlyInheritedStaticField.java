import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// An annotation that names a class permits writes to the static fields that the class declares,
// which code might access through a subclass.
public class SideEffectsOnlyInheritedStaticField {

  static class Base {
    static @Nullable Object f;
  }

  static class Child extends Base {}

  @SideEffectsOnly("SideEffectsOnlyInheritedStaticField.Base.class")
  static Object clearAndReturn(Object witness) {
    Base.f = null;
    return witness;
  }

  void afterCall(Object witness) {
    if (Child.f != null) {
      clearAndReturn(witness);
      // :: error: (dereference.of.nullable)
      Child.f.toString();
    }
  }

  // If `witness` is the object that `Child.f` held, then the comparison is true, and `Child.f` is
  // null afterward.
  void inComparison(Object witness) {
    if (Child.f == clearAndReturn(witness)) {
      // :: error: (dereference.of.nullable)
      Child.f.toString();
    }
  }
}
