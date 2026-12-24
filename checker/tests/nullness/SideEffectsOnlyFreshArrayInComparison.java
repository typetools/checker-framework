import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// A call that side-effects only a fresh array whose elements are all null or fresh arrays reaches
// no existing object, so it cannot change an operand of the comparison that contains it.
public class SideEffectsOnlyFreshArrayInComparison {

  static class Holder {
    @Nullable Object item;
  }

  @SideEffectsOnly("#1")
  static Object touch(Object array, Object witness) {
    return witness;
  }

  void freshEmptyArray(Holder h, Object witness) {
    if (h.item == touch(new Object[0], witness)) {
      h.item.toString();
    }
  }

  void freshArrayWithoutInitializers(Holder h, Object witness) {
    // :: error: [new.array]
    if (h.item == touch(new @Nullable Object[2][3], witness)) {
      h.item.toString();
    }
  }

  void freshArrayWithNullInitializer(Holder h, Object witness) {
    if (h.item == touch(new @Nullable Object[] {null}, witness)) {
      h.item.toString();
    }
  }

  // The call might reach `h` through the array, and set `h.item` to null.
  void freshArrayWithAliasInitializer(Holder h, Object witness) {
    if (h.item == touch(new Object[] {h}, witness)) {
      // :: error: (dereference.of.nullable)
      h.item.toString();
    }
  }
}
