import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// A call that side-effects an object might write any field or element of an object that might be
// the same object.
public class SideEffectsOnlyWholeObjectAlias {

  static class Box {
    @Nullable Object item;

    @SideEffectFree
    Box() {}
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
  static void clearNullable(@Nullable Box b) {
    if (b != null) {
      b.item = null;
    }
  }

  // A call that side-effects only null modifies no object.
  void fieldUnchangedByNullArgument(Box a) {
    if (a.item != null) {
      clearNullable(null);
      a.item.toString();
    }
  }

  // A nullable argument might be `a`.
  void fieldOfNullableAlias(Box a, @Nullable Box b) {
    if (a.item != null) {
      clearNullable(b);
      // :: error: (dereference.of.nullable)
      a.item.toString();
    }
  }

  @Pure
  Box getBox() {
    return box;
  }

  // `getBox()` might return `b`.
  void fieldOfMethodCallResult(Box b) {
    if (getBox().item != null) {
      clear(b);
      // :: error: (dereference.of.nullable)
      getBox().item.toString();
    }
  }

  static class Holder {
    Box box = new Box();
  }

  // `holder.box` might be `a`.  The annotation lists the object that the call passes, not the field
  // `holder.box` that holds it.
  void fieldOfAliasPassedAsField(Box a, Holder holder) {
    if (a.item != null) {
      clear(holder.box);
      // :: error: (dereference.of.nullable)
      a.item.toString();
    }
  }

  // `boxes[0]` might be `a`.
  void fieldOfAliasPassedAsElement(Box a, Box[] boxes) {
    if (a.item != null) {
      clear(boxes[0]);
      // :: error: (dereference.of.nullable)
      a.item.toString();
    }
  }

  Box box = new Box();

  @SideEffectsOnly("this.box")
  void reassignBox() {
    box = new Box();
  }

  @SideEffectsOnly("this.box")
  void clearBoxItem() {
    box.item = null;
  }

  // A call that side-effects the field `this.box` might reassign it, but it might also modify the
  // object that it holds, which `a` might be.
  void fieldOfObjectInReassignedField(Box a) {
    if (a.item != null) {
      reassignBox();
      // :: error: (dereference.of.nullable)
      a.item.toString();
    }
    if (a.item != null) {
      clearBoxItem();
      // :: error: (dereference.of.nullable)
      a.item.toString();
    }
  }

  // No object is both a Box and an Other.
  void fieldOfUnrelatedObjectInReassignedField(Other o) {
    if (o.item != null) {
      clearBoxItem();
      o.item.toString();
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

  // A fresh array is not `a`.
  void elementOfFreshArray(@Nullable Object[] a) {
    if (a[0] != null) {
      clearElement(new Object[1]);
      a[0].toString();
    }
  }

  // The call might side-effect `b`, which the fresh array holds and which might be `a`.
  void elementOfArrayInFreshArray(@Nullable Object[] a, @Nullable Object[] b) {
    if (a[0] != null) {
      clearElement(new @Nullable Object[][] {b});
      // :: error: (dereference.of.nullable)
      a[0].toString();
    }
  }

  @SideEffectsOnly("#1")
  static void clearElementOfRow(@Nullable Object[][] rows) {
    rows[0][0] = null;
  }

  // The fresh array holds `a`, so the call might change `a[0]`.
  void elementOfInitializerOfFreshArray(@Nullable Object[] a) {
    if (a[0] != null) {
      clearElementOfRow(new @Nullable Object[][] {a});
      // :: error: (dereference.of.nullable)
      a[0].toString();
    }
  }

  static class Outer {
    final Box inner = new Box();
  }

  @SideEffectsOnly("#1")
  static void clearInner(Outer o) {
    o.inner.item = null;
  }

  // `a` might be `b`.  A final field cannot be reassigned, but the object that it refers to can be
  // modified.
  void fieldThroughFinalFieldOfAlias(Outer a, Outer b) {
    if (b.inner.item != null) {
      clearInner(a);
      // :: error: (dereference.of.nullable)
      b.inner.item.toString();
    }
  }

  // No object is both an Outer and an Other.
  void fieldThroughFinalFieldOfUnrelated(Outer a, Other o) {
    if (a.inner.item != null) {
      clearOther(o);
      a.inner.item.toString();
    }
  }

  static class Getter {
    @Nullable Object item;

    @Pure
    @Nullable Object get() {
      return item;
    }
  }

  @SideEffectsOnly("#1")
  static void clearGetter(Getter g) {
    g.item = null;
  }

  @Pure
  static @Nullable Object getItem(Getter g) {
    return g.item;
  }

  // `a` might be `b`, and `get()` reads a field that the call writes.
  void callOnAlias(Getter a, Getter b) {
    if (a.get() != null) {
      clearGetter(b);
      // :: error: (dereference.of.nullable)
      a.get().toString();
    }
  }

  // `a` might be `b`, and `getItem` reads a field that the call writes.
  void callWithAliasArgument(Getter a, Getter b) {
    if (getItem(a) != null) {
      clearGetter(b);
      // :: error: (dereference.of.nullable)
      getItem(a).toString();
    }
  }

  static class GetterHolder {
    final Getter getter = new Getter();
  }

  @SideEffectsOnly("#1")
  static void clearHeldGetter(GetterHolder k) {
    k.getter.item = null;
  }

  // `h` might be `k`, and `h.getter` is reached from `h` through a final field.
  void callOnFinalFieldOfAlias(GetterHolder h, GetterHolder k) {
    if (h.getter.get() != null) {
      clearHeldGetter(k);
      // :: error: (dereference.of.nullable)
      h.getter.get().toString();
    }
  }

  // No object is both a Getter and an Other.
  void callOnUnrelated(Getter a, Other o) {
    if (a.get() != null) {
      clearOther(o);
      a.get().toString();
    }
  }

  @SideEffectsOnly("#1[0]")
  static void clearFirst(Box... boxes) {
    boxes[0].item = null;
  }

  // `holder.box` might be `a`.  The first call passes only `holder.box` as an element of a varargs
  // formal parameter.  The second call also passes a fresh object, which has no representation as a
  // JavaExpression.
  void fieldOfAliasPassedAsVarargsElement(Box a, Holder holder) {
    if (a.item != null) {
      clearFirst(holder.box);
      // :: error: (dereference.of.nullable)
      a.item.toString();
    }
    if (a.item != null) {
      clearFirst(holder.box, new Box());
      // :: error: (dereference.of.nullable)
      a.item.toString();
    }
  }

  static class ArrayHolder {
    @Nullable Object[] array = new @Nullable Object[1];
  }

  @SideEffectsOnly("#1[0]")
  static void clearFirstArray(@Nullable Object[]... arrays) {
    arrays[0][0] = null;
  }

  // `holder.array` might be `a`.  The first call passes only `holder.array` as an element of a
  // varargs formal parameter.  The second call also passes a fresh array that holds a fresh object,
  // which has no representation as a JavaExpression.
  void elementOfAliasPassedAsVarargsElement(@Nullable Object[] a, ArrayHolder holder) {
    if (a[0] != null) {
      clearFirstArray(holder.array);
      // :: error: (dereference.of.nullable)
      a[0].toString();
    }
    if (a[0] != null) {
      clearFirstArray(holder.array, new @Nullable Object[] {new Object()});
      // :: error: (dereference.of.nullable)
      a[0].toString();
    }
  }

  @Pure
  static @Nullable Object first(@Nullable Object[] values) {
    return values[0];
  }

  // A fresh array is not `b`, and the call cannot change the string that the fresh array holds.
  void freshArrayInStoredExpression(@Nullable String s, @Nullable String[] b) {
    if (first(new @Nullable String[] {s}) != null) {
      clearElement(b);
      first(new @Nullable String[] {s}).toString();
    }
    if ((new @Nullable String[] {s})[0] != null) {
      clearElement(b);
      (new @Nullable String[] {s})[0].toString();
    }
  }

  @Pure
  static @Nullable Object getFirstItem(Getter[] getters) {
    return getters[0].item;
  }

  // `a` might be `b`, and `getFirstItem` reads `a.item` through the fresh array.
  void initializerOfFreshArrayArgument(Getter a, Getter b) {
    if (getFirstItem(new Getter[] {a}) != null) {
      clearGetter(b);
      // :: error: (dereference.of.nullable)
      getFirstItem(new Getter[] {a}).toString();
    }
  }

  @Pure
  static @Nullable Getter firstGetter(@Nullable Getter... getters) {
    return getters[0];
  }

  // The checker examines each argument only once.  If it examined each argument twice, then its
  // running time would be exponential in the nesting depth, and this test would be very slow.
  void nestedVarargsCalls(@Nullable Getter a, Other o) {
    if (firstGetter(
            firstGetter(
                firstGetter(
                    firstGetter(
                        firstGetter(
                            firstGetter(
                                firstGetter(
                                    firstGetter(
                                        firstGetter(
                                            firstGetter(
                                                firstGetter(
                                                    firstGetter(
                                                        firstGetter(
                                                            firstGetter(
                                                                firstGetter(
                                                                    firstGetter(
                                                                        firstGetter(
                                                                            firstGetter(
                                                                                firstGetter(
                                                                                    firstGetter(
                                                                                        a))))))))))))))))))))
        != null) {
      clearOther(o);
    }
  }

  // `a` might be `b`, and the inner call reads `a` through two fresh arrays.
  void nestedVarargsCallsOnAlias(Getter a, Getter b) {
    if (firstGetter(firstGetter(a)) != null) {
      clearGetter(b);
      // :: error: (dereference.of.nullable)
      firstGetter(firstGetter(a)).toString();
    }
  }

  @Pure
  static @Nullable Object firstOfArray(@Nullable Object[] values) {
    return values.length == 0 ? null : values[0];
  }

  @Pure
  static int length(Getter g) {
    return g.item == null ? 0 : 1;
  }

  // `a` might be `b`, so the call might change the dimension of the fresh array.
  void changedDimensionOfFreshArray(Getter a, Getter b) {
    if (firstOfArray(new @Nullable Object[length(a)]) != null) {
      clearGetter(b);
      // :: error: (dereference.of.nullable)
      firstOfArray(new @Nullable Object[length(a)]).toString();
    }
  }

  // `a` might be `b`, so the call might change an initializer of the fresh array.
  void changedInitializerOfFreshArray(Getter a, Getter b) {
    if ((new @Nullable Object[] {a.item})[0] != null) {
      clearGetter(b);
      // :: error: (dereference.of.nullable)
      (new @Nullable Object[] {a.item})[0].toString();
    }
    if ((new @Nullable Object[] {a.get()})[0] != null) {
      clearGetter(b);
      // :: error: (dereference.of.nullable)
      (new @Nullable Object[] {a.get()})[0].toString();
    }
  }
}
