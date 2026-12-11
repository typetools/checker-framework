import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// A call that side-effects an object might write any field or element of an object that might be
// the same object.
public class SideEffectsOnlyWholeObjectAlias {

  static class Box {
    @Nullable Object item;
  }

  static class Other {
    @Nullable Object item;
  }

  @SideEffectsOnly("#1")
  static void clear(Box b) {
    b.item = null;
  }

  @SideEffectsOnly("#1")
  static void clearOther(Other o) {
    o.item = null;
  }

  @SideEffectsOnly("#1")
  static void clearElement(@Nullable Object[] array) {
    array[0] = null;
  }

  // `a` might be `b`.
  void fieldOfAlias(Box a, Box b) {
    if (a.item != null) {
      clear(b);
      // :: error: (dereference.of.nullable)
      a.item.toString();
    }
  }

  @SideEffectsOnly("#1")
  static Object clearAndGet(Box b) {
    b.item = null;
    return new Object();
  }

  // `a` might be `b`, so the call might change `a.item` after the left operand reads it.
  void fieldOfAliasInComparison(Box a, Box b) {
    if (a.item == clearAndGet(b)) {
      // :: error: (dereference.of.nullable)
      a.item.toString();
    }
  }

  // No object is both a Box and an Other.
  void fieldOfUnrelated(Box a, Other o) {
    if (a.item != null) {
      clearOther(o);
      a.item.toString();
    }
  }

  // `a` might be `b`.
  void elementOfAlias(@Nullable Object[] a, @Nullable Object[] b) {
    if (a[0] != null) {
      clearElement(b);
      // :: error: (dereference.of.nullable)
      a[0].toString();
    }
  }
}
