import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// javac infers an intersection type, such as `Base & Tag`, as the component type of a generic array
// creation, but the run-time class of the array is an array of the erasure, `Base[]`.  So an
// element
// of the array need not have every bound of the intersection type.
public class InferredIntersectionArrayElementAliasing {

  interface Tag {}

  static class Base {
    @Nullable Object f;
  }

  static class Left extends Base implements Tag {}

  static class Right extends Base implements Tag {}

  // This class is final and does not implement `Tag`.
  static final class Sibling extends Base {}

  @SafeVarargs
  static <T> T[] pack(T... values) {
    return values;
  }

  @SideEffectsOnly("#1.f")
  static void clearF(Sibling s) {
    s.f = null;
  }

  static void fieldAssignment(Sibling sibling) {
    var a = pack(new Left(), new Right());
    Base[] wide = a;
    wide[0] = sibling;
    if (sibling.f != null) {
      // `a[0]` and `sibling` are the same object, so this assignment sets `sibling.f` to null.
      a[0].f = null;
      // :: error: [dereference.of.nullable]
      sibling.f.toString();
    }
  }

  static void sideEffectsOnlyCall(Sibling sibling) {
    var a = pack(new Left(), new Right());
    Base[] wide = a;
    wide[0] = sibling;
    if (a[0].f != null) {
      // `a[0]` and `sibling` are the same object, so this call sets `a[0].f` to null.
      clearF(sibling);
      // :: error: [dereference.of.nullable]
      a[0].f.toString();
    }
  }
}
