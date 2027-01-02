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
  static Object clearAndGet(Box b, Object witness) {
    b.item = null;
    return witness;
  }

  // `a` might be `b`, so the call might change `a.item` after the left operand reads it.  If `a` is
  // `b` and `a.item` is `witness`, then the comparison is true, and `a.item` is null afterward.
  void fieldOfAliasInComparison(Box a, Box b, Object witness) {
    if (a.item == clearAndGet(b, witness)) {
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

  @SideEffectsOnly("#1")
  static Object clearNullableAndGet(@Nullable Box b, Object witness) {
    if (b != null) {
      b.item = null;
    }
    return witness;
  }

  // A call that side-effects only null modifies no object.
  void fieldUnchangedByNullArgument(Box a, Object witness) {
    if (a.item != null) {
      clearNullable(null);
      a.item.toString();
    }
    if (a.item == clearNullableAndGet(null, witness)) {
      a.item.toString();
    }
  }

  @Pure
  @Nullable Object readBoxItem() {
    return box.item;
  }

  // A call that side-effects only null writes nothing, so it does not change the result of a pure
  // method.
  void methodResultUnchangedByNullArgument(Object witness) {
    if (readBoxItem() == clearNullableAndGet(null, witness)) {
      readBoxItem().toString();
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

  void fieldOfAliasPassedAsFieldInComparison(Box a, Holder holder, Object witness) {
    if (a.item == clearAndGet(holder.box, witness)) {
      // :: error: (dereference.of.nullable)
      a.item.toString();
    }
  }

  static class NullableBoxHolder {
    @Nullable Box box;
  }

  // The call might modify the object that `q.box` refers to.  No object is both a
  // NullableBoxHolder and a Box, but `q.box.item` might refer back to `q`, through which the call
  // might set `q.box` to null; and `p` might be `q`.
  void fieldHoldingSideEffectedObjectInComparison(
      NullableBoxHolder p, NullableBoxHolder q, Object witness) {
    if (p.box == clearNullableAndGet(q.box, witness)) {
      // :: error: (dereference.of.nullable)
      p.box.toString();
    }
  }

  // The call might modify the object that `q[0]` refers to.  No object is both a Box[] and a Box,
  // but `q[0].item` might refer back to `q`, through which the call might set `q[0]` to null; and
  // `p` might be `q`.
  void elementHoldingSideEffectedObjectInComparison(
      @Nullable Box[] p, @Nullable Box[] q, Object witness) {
    if (p[0] == clearNullableAndGet(q[0], witness)) {
      // :: error: (dereference.of.nullable)
      p[0].toString();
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

  @SideEffectsOnly("#1")
  static Box touch(@Nullable Box b) {
    if (b != null) {
      b.item = null;
    }
    return new Box();
  }

  static class NullableHolder {
    @Nullable Box box;
  }

  // A call that side-effects the object that `holder.box` holds might reassign `holder.box`:
  // `holder.box.item` might refer back to `holder`, through which the call might set `holder.box`
  // to null, even though no object is both a Box and a NullableHolder.
  void slotOfSideEffectedObject(NullableHolder holder) {
    if (holder.box == touch(holder.box)) {
      // :: error: (dereference.of.nullable)
      holder.box.toString();
    }
  }

  static class OwnedHolder {
    @Nullable Owned owned;
  }

  static class Owned {
    final OwnedHolder owner;

    @SideEffectFree
    Owned(OwnedHolder owner) {
      this.owner = owner;
    }
  }

  @SideEffectsOnly("#1")
  static Owned clearOwner(@Nullable Owned o, Owned fallback) {
    if (o == null) {
      return fallback;
    }
    o.owner.owned = null;
    return o;
  }

  // If `holder.owned.owner` is `holder`, then the call sets `holder.owned` to null and returns the
  // non-null value that it held before the call.
  void slotOfSideEffectedObjectWithBacklink(OwnedHolder holder, Owned fallback) {
    if (holder.owned == clearOwner(holder.owned, fallback)) {
      // :: error: (dereference.of.nullable)
      holder.owned.toString();
    }
  }

  // As above, but the call receives the object through a local variable rather than through
  // `holder.owned`.  If `arg` is `holder.owned` and `arg.owner` is `holder`, then the call sets
  // `holder.owned` to null and returns `arg`.
  void slotOfSideEffectedObjectWithBacklinkThroughLocal(
      OwnedHolder holder, Owned arg, Owned fallback) {
    if (holder.owned == clearOwner(arg, fallback)) {
      // :: error: (dereference.of.nullable)
      holder.owned.toString();
    }
  }

  @SideEffectsOnly("#1")
  static int[] touchInts(int @Nullable [] a) {
    if (a != null && a.length > 0) {
      a[0] = 0;
    }
    // Return the argument, so that the comparisons with it below can be true.
    return a != null ? a : new int[1];
  }

  static class NullableIntsHolder {
    int @Nullable [] ints;
  }

  // An int[] reaches no other object, so a call that side-effects the array that `holder.ints`
  // holds does not reassign `holder.ints`, and `holder.ints` is the non-null result of the call.
  void slotOfSideEffectedIntArray(NullableIntsHolder holder) {
    if (holder.ints == touchInts(holder.ints)) {
      holder.ints.toString();
    }
  }

  // The call might modify `holder.box.item`.
  void fieldOfSideEffectedObject(Holder holder) {
    if (holder.box.item == touch(holder.box)) {
      // :: error: (dereference.of.nullable)
      holder.box.item.toString();
    }
  }

  // The call might reassign `boxes[0]`:  `boxes[0].item` might refer to `boxes`.
  void elementOfSideEffectedObject(@Nullable Box[] boxes) {
    if (boxes[0] == touch(boxes[0])) {
      // :: error: (dereference.of.nullable)
      boxes[0].toString();
    }
  }

  // An int[] reaches no other object, so the call does not reassign `rows[0]`.
  void elementOfSideEffectedIntArray(int[] @Nullable [] rows) {
    if (rows[0] == touchInts(rows[0])) {
      rows[0].toString();
    }
  }

  // The call modifies only the contents of the int[] that `b[0]` or `a[0]` holds.  It does not
  // reassign `a[0]`, even if `a` is `b`.
  void rowReferenceAfterRowIsSideEffected(int[] @Nullable [] a, int[] @Nullable [] b) {
    if (a[0] != null) {
      touchInts(b[0]);
      a[0].toString();
      touchInts(a[0]);
      a[0].toString();
    }
  }

  // Likewise for a field that holds an int[].
  void fieldReferenceAfterArrayIsSideEffected(NullableIntsHolder p, NullableIntsHolder q) {
    if (p.ints != null) {
      touchInts(q.ints);
      p.ints.toString();
      touchInts(p.ints);
      p.ints.toString();
    }
  }

  @SideEffectsOnly("#1")
  static void clearString(@Nullable String[] array) {
    array[0] = null;
  }

  // `a[0]` might be the array that `b[0]` holds, so the call might change `a[0][0]`.
  void elementOfRowAfterRowIsSideEffected(@Nullable String[][] a, @Nullable String[][] b) {
    if (a[0][0] != null) {
      clearString(b[0]);
      // :: error: (dereference.of.nullable)
      a[0][0].toString();
    }
  }

  @SideEffectsOnly("#1[0]")
  static void clearRow(int[] @Nullable [] rows) {
    rows[0] = null;
  }

  // The annotation lists the location `#1[0]`, so the call might reassign it.
  void rowReferenceAfterRowIsReassigned(int[] @Nullable [] a, int[] @Nullable [] b) {
    if (a[0] != null) {
      clearRow(b);
      // :: error: (dereference.of.nullable)
      a[0].toString();
    }
  }

  // The call might reassign `a[0]`:  `b[0].item` might refer to `a`.
  void boxReferenceAfterBoxIsSideEffected(@Nullable Box[] a, @Nullable Box[] b) {
    if (a[0] != null) {
      touch(b[0]);
      // :: error: (dereference.of.nullable)
      a[0].toString();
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

  @SideEffectsOnly("#1")
  static Object clearElementAndGet(@Nullable Object[] array, Object witness) {
    array[0] = null;
    return witness;
  }

  // `a` might be `b`, so the call might change `b[0]` after the left operand reads it.  The call
  // does not change `o`, which holds the value that the left operand read.
  void elementOfAliasInComparison(@Nullable Object[] a, @Nullable Object[] b, Object witness) {
    @Nullable Object o;
    if ((o = b[0]) == clearElementAndGet(a, witness)) {
      o.toString();
      // :: error: (dereference.of.nullable)
      b[0].toString();
    }
  }

  static class Outer {
    final Box inner = new Box();
  }

  @SideEffectsOnly("#1")
  static void clearInner(Outer o) {
    o.inner.item = null;
  }

  @SideEffectsOnly("#1")
  static Object clearInnerAndGet(Outer o, Object witness) {
    o.inner.item = null;
    return witness;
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

  void fieldThroughFinalFieldOfAliasInComparison(Outer a, Outer b, Object witness) {
    if (b.inner.item == clearInnerAndGet(a, witness)) {
      // :: error: (dereference.of.nullable)
      b.inner.item.toString();
    }
  }

  // `c` is the object that `a.inner` refers to, which the call might modify, though no object is
  // both an Outer and a Box.
  void fieldOfLocalAliasOfReachedObjectInComparison(Outer a, Object witness) {
    Box c = a.inner;
    if (c.item == clearInnerAndGet(a, witness)) {
      // :: error: (dereference.of.nullable)
      c.item.toString();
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
      // The comparison does not refine the method call, because each evaluation passes a different
      // array, and the method's result might depend on the identity of the array.
      // :: error: (dereference.of.nullable)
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
