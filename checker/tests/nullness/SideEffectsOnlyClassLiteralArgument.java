import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// A call that side-effects a formal parameter for which the caller passes a class literal receives
// a `Class` object.  That does not permit the call to write the static fields of the literal's
// operand, as an annotation that names that static state does.
public class SideEffectsOnlyClassLiteralArgument {

  static class Box {
    static @Nullable Object f;
  }

  @SideEffectsOnly("#1")
  static Object touch(Class<?> c, Object witness) {
    return witness;
  }

  @SideEffectsOnly("SideEffectsOnlyClassLiteralArgument.Box.f")
  static void clearStatic() {
    Box.f = null;
  }

  void classLiteralArgument(Object witness) {
    if (Box.f != null) {
      touch(Box.class, witness);
      Box.f.toString();
    }
  }

  void classLiteralArgumentInComparison(Object witness) {
    if (Box.f == touch(Box.class, witness)) {
      Box.f.toString();
    }
  }

  void explicitStaticState() {
    if (Box.f != null) {
      clearStatic();
      // :: error: [dereference.of.nullable]
      Box.f.toString();
    }
  }
}
