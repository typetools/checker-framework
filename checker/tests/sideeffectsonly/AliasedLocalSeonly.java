// A local variable that is assigned only expressions that the `@SideEffectsOnly` annotation covers
// is an alias of them, so modifying the variable's value is covered too.

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class AliasedLocalSeonly {

  List<Integer> covered = new ArrayList<>();

  static List<Integer> uncovered = new ArrayList<>();

  @SideEffectsOnly("this")
  void aliasOfField() {
    List<Integer> alias = this.covered;
    alias.add(1);
  }

  @SideEffectsOnly("#1")
  void aliasOfParameter(List<Integer> lst) {
    List<Integer> alias;
    alias = lst;
    alias.add(1);
  }

  @SideEffectsOnly("this")
  void aliasOfAlias() {
    List<Integer> alias1 = covered;
    List<Integer> alias2 = alias1;
    alias2.add(1);
  }

  @SideEffectsOnly("this")
  void aliasOfParenthesized() {
    List<Integer> alias = (this.covered);
    alias.add(1);
  }

  @SideEffectsOnly("this")
  void aliasOfCast() {
    Object obj = covered;
    @SuppressWarnings("unchecked")
    List<Integer> alias = ((List<Integer>) (obj));
    alias.add(1);
  }

  @SideEffectsOnly("this")
  void aliasOfCastUncovered() {
    @SuppressWarnings("unchecked")
    List<Integer> alias = (List<Integer>) (Object) uncovered;
    // :: error: (purity.incorrect.sideeffectsonly)
    alias.add(1);
  }

  @SideEffectsOnly("this")
  void aliasOfUncovered() {
    List<Integer> alias = uncovered;
    // :: error: (purity.incorrect.sideeffectsonly)
    alias.add(1);
  }

  @SideEffectsOnly("this")
  void aliasReassigned(boolean b) {
    List<Integer> alias = covered;
    if (b) {
      alias = uncovered;
    }
    // :: error: (purity.incorrect.sideeffectsonly)
    alias.add(1);
  }

  @SideEffectsOnly("this")
  void aliasInLoop() {
    // An enhanced `for` loop's variable is not an alias of any expression.
    for (List<Integer> alias : List.of(covered)) {
      // :: error: (purity.incorrect.sideeffectsonly)
      alias.add(1);
    }
  }

  @SideEffectsOnly("this")
  void loopVariableReassigned(List<List<Integer>> lists) {
    // Each iteration assigns the loop variable, so assigning a covered expression to it in the
    // body does not make it an alias.
    for (List<Integer> alias : lists) {
      // :: error: (purity.incorrect.sideeffectsonly)
      alias.add(1);
      alias = covered;
    }
  }

  static class Node {
    int val;
    Node next;
    static Node global = new Node();
  }

  @SideEffectsOnly("this")
  void staticFieldThroughAlias() {
    // A static field is not reached through the expression that qualifies it.
    Node alias = this.head;
    alias.val = 0;
    // :: error: (purity.incorrect.sideeffectsonly)
    alias.global.val = 0;
    // :: error: (purity.incorrect.sideeffectsonly)
    this.head.global.val = 0;
  }

  Node head = new Node();

  static Node uncoveredHead = new Node();

  @SideEffectsOnly("this")
  void traversal() {
    // `cur` is assigned a value that mentions `cur` itself.
    Node cur = this.head;
    while (cur != null) {
      cur.val = 0;
      cur = cur.next;
    }
  }

  @SideEffectsOnly("this")
  void traversalWithNullInitializedLocal() {
    // `prev` holds `null` or a node that is reached through `this`.
    Node prev = null;
    Node cur = this.head;
    while (cur != null) {
      prev = cur;
      cur = cur.next;
    }
    prev.val = 0;
  }

  @SideEffectsOnly("this")
  void traversalWithNullInitializedLocalStoresParameter(Node x) {
    Node prev = null;
    Node cur = this.head;
    while (cur != null) {
      prev = cur;
      cur = cur.next;
    }
    // The check is flow-insensitive.  This store might change what `cur.next` denotes, so `cur`,
    // and therefore `prev`, might hold `x`, which is not reached through `this`.
    // :: error: (purity.incorrect.sideeffectsonly)
    prev.next = x;
  }

  @SideEffectsOnly("this")
  void nullOrUncovered(boolean b, Node x) {
    Node n = b ? null : uncoveredHead;
    // :: error: (purity.incorrect.sideeffectsonly)
    n.next = x;
  }

  @SideEffectsOnly("this")
  void traversalUncovered() {
    Node cur = uncoveredHead;
    while (cur != null) {
      // :: error: (purity.incorrect.sideeffectsonly)
      cur.val = 0;
      cur = cur.next;
    }
  }

  @SideEffectsOnly("this")
  void mutuallyDependentAliases(boolean b) {
    List<Integer> a = this.covered;
    List<Integer> c = a;
    if (b) {
      a = c;
    }
    a.add(1);
    c.add(1);
  }

  @SideEffectsOnly("this")
  void mutuallyDependentAliasesUncovered(boolean b) {
    List<Integer> a = uncovered;
    List<Integer> c = a;
    if (b) {
      a = c;
    }
    // :: error: (purity.incorrect.sideeffectsonly)
    a.add(1);
    // :: error: (purity.incorrect.sideeffectsonly)
    c.add(1);
  }

  List<Integer> covered2 = new ArrayList<>();

  @SideEffectsOnly("this")
  void aliasOfConditional(boolean b) {
    List<Integer> alias = b ? this.covered : (this.covered2);
    alias.add(1);
  }

  @SideEffectsOnly("this")
  void aliasOfConditionalUncovered(boolean b) {
    List<Integer> alias = b ? this.covered : uncovered;
    // :: error: (purity.incorrect.sideeffectsonly)
    alias.add(1);
  }

  @SideEffectsOnly("this")
  void fieldReassignedAfterAliasing() {
    // The check is flow-insensitive, so the alias might hold either the list that `this.covered`
    // referred to on entry to the method or the new list.  A write to a field of either list is
    // permitted.  But `add` might also modify an object that is reached through the new list, and
    // a field of the new list might be an object that existed before the call.
    List<Integer> alias = this.covered;
    this.covered = new ArrayList<>();
    // :: error: (purity.incorrect.sideeffectsonly)
    alias.add(1);
  }

  Object[] coveredArray = new Object[1];

  static Object uncoveredObject = new Object();

  @SideEffectsOnly("#1")
  static void modifyArray(Object[] a) {
    a[0] = null;
  }

  @SideEffectsOnly("this")
  void arrayElementWriteKeepsAlias() {
    // Assigning to an element of `alias` does not assign to `alias` itself, so `alias` remains an
    // alias of `this.coveredArray`, and the store is permitted.  But `modifyArray` might modify
    // the objects that are reached through `alias`, which include `uncoveredObject`.
    Object[] alias = this.coveredArray;
    alias[0] = uncoveredObject;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyArray(alias);
  }

  void arrayElementWriteIsNotAliasing() {
    Object[] captured = new Object[1];
    class Local {
      Object field = new Object();

      @SideEffectsOnly("this")
      void m() {
        // Assigning to an element of `captured` does not make `captured` an alias of `this.field`.
        // :: error: (purity.incorrect.sideeffectsonly)
        captured[0] = this.field;
        // :: error: (purity.incorrect.sideeffectsonly)
        modifyArray(captured);
      }
    }
  }

  @SideEffectsOnly("this")
  void aliasOfAssignmentExpression() {
    List<Integer> alias1;
    List<Integer> alias2 = (alias1 = this.covered);
    alias2.add(1);
    alias1.add(1);
  }

  @SideEffectsOnly("this")
  void aliasOfUncoveredAssignmentExpression() {
    List<Integer> alias1;
    List<Integer> alias2 = (alias1 = uncovered);
    // :: error: (purity.incorrect.sideeffectsonly)
    alias2.add(1);
  }

  static class Sub extends AliasedLocalSeonly {
    @SideEffectsOnly("super.covered")
    void aliasOfSuperField() {
      List<Integer> alias = super.covered;
      alias.add(1);
    }
  }

  static class Cell {
    int val;

    @SideEffectFree
    Cell() {}
  }

  @SideEffectsOnly("#1")
  static void modifyFirstElement(Cell[] a) {
    a[0].val = 1;
  }

  @SideEffectsOnly("this")
  void preExistingObjectInFreshArray(Cell n) {
    // `a` is a new array, but it holds `n`, which existed before the call.
    Cell[] a = new Cell[1];
    a[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(a);
  }

  @SideEffectsOnly("this")
  void preExistingObjectInArrayInitializer(Cell n) {
    Cell[] a = new Cell[] {n};
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(a);
  }

  @SideEffectsOnly("this")
  void preExistingObjectInShortArrayInitializer(Cell n) {
    Cell[] a = {n};
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(a);
  }

  @SideEffectsOnly("this")
  void preExistingObjectInArrayCreationArgument(Cell n) {
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(new Cell[] {n});
  }

  @SideEffectsOnly("#1")
  static void modifyFirstVararg(Cell... a) {
    a[0].val = 1;
  }

  @SideEffectsOnly("this")
  void preExistingObjectAsVararg(Cell n) {
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstVararg(n);
  }

  @SideEffectsOnly("this")
  void freshArrayAsVararg() {
    Cell[] a = new Cell[1];
    modifyFirstVararg(a);
  }

  @SideEffectsOnly("#1")
  static void modifyFirstInner(Cell[][] a) {
    a[0][0].val = 1;
  }

  @SideEffectsOnly("this")
  void preExistingObjectInNestedArrayInitializer(Cell n) {
    Cell[][] a = {{n}};
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstInner(a);
  }

  @SideEffectsOnly("this")
  void newObjectInArrayInitializer() {
    Cell[] a = {new Cell()};
    modifyFirstElement(a);
  }

  @SideEffectsOnly("this")
  void preExistingObjectStoredThroughAlias(Cell n) {
    Cell[] a = new Cell[1];
    Cell[] b = a;
    b[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(a);
  }

  @SideEffectsOnly("this")
  void preExistingObjectStoredThroughCast(Cell n) {
    Cell[] a = new Cell[1];
    ((Cell[]) a)[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(a);
  }

  @SideEffectsOnly("this")
  void newObjectInFreshArray() {
    Cell[] a = new Cell[1];
    a[0] = new Cell();
    modifyFirstElement(a);
  }

  @SideEffectsOnly("#1")
  static void modifyIntArray(int[] a) {
    a[0] = 2;
  }

  @SideEffectsOnly("this")
  void primitiveElementInFreshArray() {
    // A primitive element cannot be a pre-existing object.
    int[] a = new int[1];
    a[0] = 1;
    modifyIntArray(a);
  }

  @SideEffectsOnly("#1")
  static void modifyInnerIntArray(int[][] a) {
    a[0][0] = 2;
  }

  @SideEffectsOnly("this")
  void preExistingRowInFreshArray(int[] row) {
    // `a` is a new array, but it holds `row`, which existed before the call.
    int[][] a = new int[1][];
    a[0] = row;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyInnerIntArray(a);
  }

  @SideEffectsOnly("this")
  void nullInArrayInitializer() {
    Cell[] a = {null};
    modifyFirstElement(a);
  }

  @SideEffectsOnly("this")
  void nullStoredInFreshArray() {
    Cell[] a = new Cell[1];
    a[0] = null;
    modifyFirstElement(a);
  }

  @SideEffectsOnly("this")
  void preExistingObjectInStoredArrayInitializer(Cell n) {
    Cell[][] a = new Cell[1][];
    a[0] = new Cell[] {n};
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstInner(a);
  }

  @SideEffectsOnly("this")
  void newObjectInStoredArrayInitializer() {
    Cell[][] a = new Cell[1][];
    a[0] = new Cell[] {new Cell()};
    modifyFirstInner(a);
  }

  @SideEffectsOnly("this")
  void freshLocalInArrayInitializer() {
    Cell n = new Cell();
    Cell[] a = {n};
    modifyFirstElement(a);
  }

  @SideEffectsOnly("this")
  void freshArrayHoldingPreExistingObjectInArrayInitializer(Cell n) {
    Cell[] inner = {n};
    Cell[][] a = {inner};
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstInner(a);
  }

  Cell cell = new Cell();

  @SideEffectsOnly("this")
  void permittedObjectInArrayCreationArgument() {
    // The callee may modify `this.cell`, which the annotation permits.
    modifyFirstElement(new Cell[] {this.cell});
  }

  @SideEffectsOnly("this")
  void permittedObjectAsVararg() {
    modifyFirstVararg(this.cell);
  }

  @SideEffectsOnly("this")
  void permittedAndPreExistingObjectsAsVarargs(Cell n) {
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstVararg(this.cell, n);
  }

  @SideEffectsOnly("this")
  void permittedObjectInArrayInitializer() {
    Cell[] a = {this.cell};
    modifyFirstElement(a);
  }

  @SideEffectsOnly("this")
  void permittedObjectStoredInFreshArray() {
    Cell[] a = new Cell[1];
    a[0] = this.cell;
    modifyFirstElement(a);
  }

  interface Action {
    void run();
  }

  @SideEffectsOnly("this")
  void storeInLambdaBody(Cell n) {
    Cell[] a = {new Cell()};
    // The lambda body might run during this method, if the method passes the lambda somewhere, and
    // then it stores `n` into the array that `a` holds.
    Action unused =
        () -> {
          Cell[] b = a;
          b[0] = n;
        };
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(a);
  }

  @SideEffectsOnly("#1")
  static void clearFirst(Object[] a) {
    a[0] = null;
  }

  @SideEffectsOnly("this")
  void castImmutableInArrayInitializer() {
    // The element is a String, which cannot be modified, even though its static type is Object.
    Object[] a = {(Object) "text"};
    clearFirst(a);
  }

  @SideEffectsOnly("this")
  void boxedPrimitiveInArrayInitializer() {
    // The element is a boxed primitive, which cannot be modified.
    Object boxed = 1;
    Object[] a = {boxed};
    clearFirst(a);
  }

  @SideEffectsOnly("this")
  void boxedPrimitiveParameterInArrayInitializer(int p) {
    // The element is a boxed primitive, which cannot be modified, though `p` is not fresh.
    Object boxed = p;
    Object[] a = {boxed};
    clearFirst(a);
  }

  @SideEffectsOnly("this")
  void boxedPrimitiveOrPreExistingObjectInArrayInitializer(boolean flag, Object p) {
    Object o = flag ? (Object) 1 : p;
    Object[] a = {o};
    // :: error: (purity.incorrect.sideeffectsonly)
    clearFirst(a);
  }

  @SideEffectsOnly("this")
  void newObjectInArrayCreationArgument() {
    modifyFirstElement(new Cell[] {new Cell()});
  }

  @SideEffectsOnly("this")
  void newObjectAsVararg() {
    modifyFirstVararg(new Cell());
  }

  @SideEffectsOnly("this")
  void castPermittedObjectInArrayCreationArgument() {
    modifyFirstElement(new Cell[] {(Cell) (Object) this.cell});
  }

  @SideEffectsOnly("this")
  void castPreExistingObjectInArrayCreationArgument(Cell n) {
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(new Cell[] {(Cell) (Object) n});
  }

  @SideEffectsOnly("#1[0]")
  static void modifyFirstArray(Cell[]... a) {
    a[0][0].val = 1;
  }

  // In a call to `modifyFirstArray`, `#1[0]` is the first argument.
  @SideEffectsOnly("this")
  void arrayCreationAsVarargsElement(Cell n) {
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstArray(new Cell[] {n});
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstArray(new Cell[] {n}, new Cell[] {new Cell()});
    modifyFirstArray(new Cell[] {this.cell});
    modifyFirstArray(new Cell[] {new Cell()});
    modifyFirstArray(new Cell[] {null});
    // The callee may modify only the first argument.
    modifyFirstArray(new Cell[] {new Cell()}, new Cell[] {n});
  }

  static class FirstArrayModifier {
    @SideEffectsOnly("#1[0]")
    FirstArrayModifier(Cell[]... a) {
      a[0][0].val = 1;
    }
  }

  @SideEffectsOnly("this")
  void arrayCreationAsConstructorVarargsElement(Cell n) {
    // :: error: (purity.incorrect.sideeffectsonly)
    new FirstArrayModifier(new Cell[] {n});
    new FirstArrayModifier(new Cell[] {this.cell});
    new FirstArrayModifier(new Cell[] {new Cell()});
    new FirstArrayModifier(new Cell[] {null});
  }

  int counter;

  class Inner {
    @SideEffectsOnly("#1")
    void writeOuterField(Cell c) {
      // :: error: (purity.incorrect.sideeffectsonly)
      AliasedLocalSeonly.this.counter = 1;
      // :: error: (purity.incorrect.sideeffectsonly)
      AliasedLocalSeonly.this.counter++;
      // :: error: (purity.incorrect.sideeffectsonly)
      AliasedLocalSeonly.this.counter += 1;
    }
  }

  @SideEffectsOnly("#1")
  static void install(Cell[] a, Cell c) {
    a[0] = c;
  }

  @SideEffectsOnly("this")
  void preExistingObjectStoredByCallee(Cell n) {
    Cell[] a = new Cell[1];
    Cell[] b = a;
    // `install` might store `n` into the array, and the next call might then modify `n`.  The
    // checking considers only aliasing that an assignment in the method body creates, so it reports
    // neither call.
    install(b, n);
    modifyFirstElement(b);
  }

  @SideEffectsOnly("this")
  void preExistingObjectStoredByOnlyCall(Cell n) {
    // `install` is the only call that receives the array, so no other call can observe `n` in it.
    Cell[] a = new Cell[1];
    install(a, n);
  }

  static class Holder {
    Cell child;

    @SideEffectFree
    Holder() {}
  }

  @SideEffectsOnly("#1")
  static void modifyChild(Holder h) {
    h.child.val = 1;
  }

  @SideEffectsOnly("this")
  void preExistingObjectInFieldOfFreshAlias(Cell n) {
    Holder a = new Holder();
    Holder b = a;
    b.child = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyChild(b);
  }

  @SideEffectsOnly("this")
  void newObjectInFieldOfFresh() {
    Holder a = new Holder();
    a.child = new Cell();
    modifyChild(a);
  }

  Cell[] saved;

  @SideEffectsOnly("this")
  void freshArrayEscapesToField(Cell n) {
    Cell[] a = new Cell[1];
    Cell[] b = a;
    this.saved = a;
    this.saved[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  @SideEffectsOnly("this")
  void freshObjectStoredInFreshArray() {
    Cell c = new Cell();
    Cell[] a = new Cell[1];
    a[0] = c;
    modifyFirstElement(a);
  }

  // A primitive value is not an object, so an array of primitives remains fresh.
  @SideEffectsOnly("this")
  void primitiveInFreshArray(int i) {
    int[] counts = new int[1];
    counts[0] = i;
  }

  @SideEffectsOnly("#1")
  void aliasOfFieldOfCastParameter(Object p) {
    Node alias = ((Node) p).next;
    alias.val = 1;
  }

  @SideEffectsOnly("this")
  void castOfFreshArray() {
    Object base = new Cell[1];
    Cell[] a = (Cell[]) base;
    a[0] = null;
  }

  @SideEffectsOnly("this")
  void castOfParameterArray(Object p) {
    Cell[] a = (Cell[]) p;
    // :: error: (purity.incorrect.sideeffectsonly)
    a[0] = null;
  }

  @SideEffectsOnly("this")
  void elementOfCleanArrayInArrayInitializer() {
    Cell[] a = {new Cell()};
    Cell[] b = {a[0]};
    modifyFirstElement(b);
  }

  @SideEffectsOnly("this")
  void elementOfPreExistingObjectArrayInArrayInitializer(Cell n) {
    Cell[] a = {n};
    Cell[] b = {a[0]};
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  // A conditional expression whose branches are a fresh local variable and null is fresh, and so
  // is an assignment expression whose value is a fresh local variable.
  @SideEffectsOnly("this")
  void conditionalOfFreshLocalOrNull(boolean flag) {
    Cell[] a = new Cell[1];
    Cell[] b = flag ? a : null;
    b[0] = null;
  }

  @SideEffectsOnly("this")
  void conditionalOfFreshLocalOrParameter(boolean flag, Cell[] p) {
    Cell[] a = new Cell[1];
    Cell[] b = flag ? a : p;
    // :: error: (purity.incorrect.sideeffectsonly)
    b[0] = null;
  }

  @SideEffectsOnly("this")
  void assignmentExpressionOfFreshLocal() {
    Cell[] a = new Cell[1];
    Cell[] c;
    Cell[] b = (c = a);
    b[0] = null;
    c[0] = null;
  }

  // Both calls receive the same array, through different local variables.  As in
  // `preExistingObjectStoredByCallee`, the aliasing that `install` might create is not considered.
  @SideEffectsOnly("this")
  void preExistingObjectStoredByCalleeThroughOtherAlias(Cell n) {
    Cell[] a = new Cell[1];
    Cell[] b = a;
    install(a, n);
    modifyFirstElement(b);
  }

  static class CellResource implements AutoCloseable {
    Cell child;

    @SideEffectFree
    CellResource() {}

    @Override
    @SideEffectsOnly("this")
    public void close() {
      child.val = 1;
    }
  }

  @SideEffectsOnly("#1")
  static void installChild(CellResource r, Cell c) {
    r.child = c;
  }

  // The implicit call to `close()` is a second call that receives the resource.  The aliasing that
  // `installChild` might create is not considered.
  @SideEffectsOnly("this")
  void preExistingObjectStoredBeforeClose(Cell n) {
    CellResource a = new CellResource();
    CellResource b = a;
    installChild(b, n);
    try (b) {}
  }

  // A static method does not receive the class name that qualifies the call.
  @SideEffectsOnly("this")
  void classQualifiedStaticCalls() {
    Cell[] a = {new Cell()};
    AliasedLocalSeonly.modifyFirstElement(a);
    AliasedLocalSeonly.modifyFirstElement(a);
  }

  static class CellHolder {
    Cell child;

    @SideEffectsOnly("this")
    CellHolder(Cell child) {
      this.child = child;
    }
  }

  @SideEffectsOnly("#1")
  static void modifyHeldChild(CellHolder h) {
    h.child.val = 1;
  }

  // The constructor might store its argument in the new object.
  @SideEffectsOnly("this")
  void preExistingObjectPassedToConstructorOfAlias(Cell n) {
    CellHolder a = new CellHolder(n);
    CellHolder b = a;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyHeldChild(b);
  }

  @SideEffectsOnly("this")
  void newObjectPassedToConstructorOfAlias() {
    CellHolder a = new CellHolder(new Cell());
    CellHolder b = a;
    modifyHeldChild(b);
  }

  Cell[][] savedRows;

  // `box` escapes, and `b` can be reached through it.
  @SideEffectsOnly("this")
  void freshArrayInPublishedArrayInitializer(Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    Cell[][] box = {b};
    this.savedRows = box;
    // `this.savedRows` is assigned a new array, an element of which might be an object that existed
    // before the call.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.savedRows[0][0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  @SideEffectsOnly("this")
  void freshArrayInUnpublishedArrayInitializer() {
    Cell[] a = {new Cell()};
    Cell[][] box = {a};
    modifyFirstElement(a);
  }

  static class StaticHolder {
    int count;
    static Cell global;

    @SideEffectFree
    StaticHolder() {}
  }

  @SideEffectsOnly("#1")
  static void incrementCount(StaticHolder h) {
    h.count++;
  }

  // Storing into a static field does not change the object that qualifies it.
  @SideEffectsOnly("StaticHolder.global")
  void storeIntoStaticFieldThroughFresh(Cell n) {
    StaticHolder h = new StaticHolder();
    h.global = n;
    incrementCount(h);
  }

  @SideEffectsOnly("this")
  void preExistingObjectInConditionalArrayInitializer(boolean flag, Cell n) {
    Cell[] a = flag ? new Cell[] {n} : new Cell[1];
    Cell[] b = a;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  @SideEffectsOnly("this")
  void newObjectInConditionalArrayInitializer(boolean flag) {
    Cell[] a = flag ? new Cell[] {new Cell()} : new Cell[1];
    Cell[] b = a;
    modifyFirstElement(b);
  }

  // `choice` might hold either array, but no assignment relates `a` and `b` to each other, so the
  // calls receive different arrays.  As in `preExistingObjectStoredByCallee`, the aliasing that
  // `install` might create is not considered.
  @SideEffectsOnly("this")
  void callsOnDistinctArraysJoinedByConditional(boolean flag, Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = {new Cell()};
    Cell[] choice = flag ? a : b;
    install(a, n);
    modifyFirstElement(b);
  }

  // `choice` might hold the array that contains `n`, but that array is not the one that `a` holds.
  @SideEffectsOnly("this")
  void distinctArraysJoinedByConditional(boolean flag, Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = {n};
    Cell[] choice = flag ? a : b;
    modifyFirstElement(a);
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(choice);
  }

  // The store through `choice` might store `n` in either array, even though `choice` might hold an
  // array that contains `n` anyway.
  @SideEffectsOnly("this")
  void storeThroughConditionalAlias(boolean flag, Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = {n};
    Cell[] choice = flag ? a : b;
    choice[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(a);
  }

  @SideEffectsOnly("this")
  void storeThroughCopyOfConditionalAlias(boolean flag, Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = {n};
    Cell[] choice = flag ? a : b;
    Cell[] copy = choice;
    copy[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(a);
  }

  // The store through `row` might store `n` in the array that `a` holds, which `box` contains.
  // (The checker reports the store itself, because `row` is not known to hold a fresh array.)
  @SideEffectsOnly("this")
  void storeThroughConditionalRow(boolean flag, Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = {n};
    Cell[][] box = {a};
    Cell[] row = flag ? box[0] : b;
    // :: error: (purity.incorrect.sideeffectsonly)
    row[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(a);
  }

  // After `choice` escapes, the store might store `n` in either array.
  @SideEffectsOnly("this")
  void storeThroughEscapedConditionalAlias(boolean flag, Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = {n};
    Cell[] choice = flag ? a : b;
    this.arrayHolder.saved = choice;
    this.arrayHolder.saved[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(a);
  }

  static class ArrayHolder {
    Cell[] saved;

    @SideEffectFree
    ArrayHolder() {}
  }

  ArrayHolder arrayHolder = new ArrayHolder();

  @SideEffectsOnly("#1")
  static void publish(Object[] args) {
    ((ArrayHolder) args[1]).saved = (Cell[]) args[0];
  }

  // One operand carries both the fresh array and a permitted object, into which the callee might
  // store the array.  The aliasing that `publish` might create is not considered.  But `publish`
  // might modify `n`, which the method stores into an object that is reached through
  // `this.arrayHolder`.
  @SideEffectsOnly("this")
  void publicationWithinOneOperand(Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    // :: error: (purity.incorrect.sideeffectsonly)
    publish(new Object[] {a, this.arrayHolder});
    this.arrayHolder.saved[0] = n;
    modifyFirstElement(b);
  }

  @SideEffectsOnly("#2")
  static void publishInto(Cell[] a, ArrayHolder[] dest) {
    dest[0].saved = a;
  }

  // `dest` is a fresh array, but it holds a pre-existing object, into which the callee might store
  // the array that `b` holds.  The aliasing that `publishInto` might create is not considered.  But
  // `publishInto` might modify `n`, which the method stores into an object that is reached through
  // `this.arrayHolder`.
  @SideEffectsOnly("this")
  void publicationIntoPermittedObjectInFreshArray(Cell n) {
    ArrayHolder[] dest = {this.arrayHolder};
    Cell[] a = {new Cell()};
    Cell[] b = a;
    // :: error: (purity.incorrect.sideeffectsonly)
    publishInto(b, dest);
    this.arrayHolder.saved[0] = n;
    modifyFirstElement(b);
  }

  // `h` holds a pre-existing object, so storing the array into it publishes the array.
  @SideEffectsOnly("this")
  void freshArrayStoredThroughLocalAliasOfField(Cell n) {
    ArrayHolder h = this.arrayHolder;
    Cell[] a = {new Cell()};
    Cell[] b = a;
    h.saved = a;
    this.arrayHolder.saved[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  static class CellIterable implements Iterable<Cell> {
    Cell child;

    @SideEffectFree
    CellIterable() {}

    @Override
    @SideEffectsOnly("this")
    public Iterator<Cell> iterator() {
      child.val = 1;
      return Collections.<Cell>emptyList().iterator();
    }
  }

  @SideEffectsOnly("#1")
  static void installIterableChild(CellIterable r, Cell c) {
    r.child = c;
  }

  // The implicit call to `iterator()` is a second call that receives the iterable.  The aliasing
  // that `installIterableChild` might create is not considered.
  @SideEffectsOnly("this")
  void preExistingObjectStoredBeforeIteration(Cell n) {
    CellIterable a = new CellIterable();
    CellIterable b = a;
    installIterableChild(a, n);
    for (Cell c : b) {}
  }

  static class RowBase {
    Cell[] row;

    @SideEffectFree
    RowBase() {}
  }

  RowBase savedBox;

  // The local class captures `a`, and its constructor stores it into the new object, which escapes.
  @SideEffectsOnly("this")
  void freshArrayCapturedByLocalClass(Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    class CapturingBox extends RowBase {
      @SideEffectsOnly("this")
      CapturingBox() {
        row = a;
      }
    }
    this.savedBox = new CapturingBox();
    // `this.savedBox` is assigned a new object, a field of which might be an object that existed
    // before the call.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.savedBox.row[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  // As in `freshArrayCapturedByLocalClass`, but the local class is declared within the initializer
  // of the local variable that holds the new object.
  @SideEffectsOnly("this")
  void localClassDeclaredInSwitchInitializer(int tag, Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    RowBase h =
        switch (tag) {
          default -> {
            class SwitchBox extends RowBase {
              @SideEffectsOnly("this")
              SwitchBox() {
                row = a;
              }
            }
            yield new SwitchBox();
          }
        };
    this.savedBox = h;
    // `this.savedBox` is assigned a new object, a field of which might be an object that existed
    // before the call.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.savedBox.row[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  static class RowWrapper {
    Cell[] row;

    @SideEffectsOnly("this")
    RowWrapper(Cell[] row) {
      this.row = row;
    }
  }

  RowWrapper savedWrapper;

  // `w` is the new `RowWrapper`, which holds the array that `a` holds, and it escapes.  No local
  // variable holds the `RowWrapper` before it is read from `box`.
  @SideEffectsOnly("this")
  void projectedInlineHolderEscapes(Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    RowWrapper[] box = {new RowWrapper(a)};
    RowWrapper w = box[0];
    this.savedWrapper = w;
    // The code assigns `this.savedWrapper` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.savedWrapper.row[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  static class OuterBox {
    RowWrapper wrapper;

    @SideEffectsOnly("this")
    OuterBox(RowWrapper wrapper) {
      this.wrapper = wrapper;
    }
  }

  // As in `projectedInlineHolderEscapes`, but the `RowWrapper` is reached through a second new
  // object, so two reads reach it.
  @SideEffectsOnly("this")
  void projectedInlineHolderEscapesThroughTwoWrappers(Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    OuterBox[] box = {new OuterBox(new RowWrapper(a))};
    OuterBox o = box[0];
    RowWrapper w = o.wrapper;
    this.savedWrapper = w;
    // The code assigns `this.savedWrapper` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.savedWrapper.row[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  // Storing a pre-existing object into another element of `box` does not change the array that `a`
  // holds.
  @SideEffectsOnly("this")
  void preExistingObjectBesideFreshArrayInArrayInitializer(Cell n) {
    Cell[] a = {new Cell()};
    Object[] box = {a, n};
    modifyFirstElement(a);
  }

  // Storing a pre-existing object into an element of `box[0]` does change the array that `a` holds.
  @SideEffectsOnly("this")
  void preExistingObjectStoredThroughContainingArray(Cell n) {
    Cell[] a = {new Cell()};
    Cell[][] box = {a};
    // :: error: (purity.incorrect.sideeffectsonly)
    box[0][0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(a);
  }

  // `row` is the array that `a[0]` and `b[0]` hold, and it escapes.
  @SideEffectsOnly("this")
  void rowOfFreshArrayEscapes(Cell n) {
    Cell[][] a = {{new Cell()}};
    Cell[][] b = a;
    Cell[] row = a[0];
    this.saved = row;
    // `row` is not known to be fresh, so `this.saved` might hold an object that existed before the
    // call.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.saved[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstInner(b);
  }

  @SideEffectsOnly("this")
  void rowOfFreshArrayStaysLocal() {
    Cell[][] a = {{new Cell()}};
    Cell[] row = a[0];
    modifyFirstInner(a);
  }

  @SideEffectFree
  static Cell[] identity(Cell[] a) {
    return a;
  }

  // `view` might be the array that `a` and `b` hold, and it escapes.
  @SideEffectsOnly("this")
  void returnedAliasEscapes(Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    Cell[] view = identity(a);
    this.saved = view;
    // The code assigns `this.saved` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.saved[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  // `row` might be a part of the object that `h` holds:  the array that `a` and `b` hold.
  @SideEffectsOnly("this")
  void storeIntoArrayReturnedByGetter(Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    RowHolder h = new RowHolder();
    h.row = a;
    Cell[] row = h.getRow();
    // :: error: (purity.incorrect.sideeffectsonly)
    row[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  // `row` is the array that `a` and `b` hold, and it escapes.
  @SideEffectsOnly("this")
  void projectedRowEscapes(Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    Cell[][] box = {a};
    Cell[] row = box[0];
    this.saved = row;
    // The code assigns `this.saved` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.saved[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  // `rows` is the intermediate array of the nested initializer, which contains the array that `a`
  // and `b` hold, and `rows` escapes.
  @SideEffectsOnly("this")
  void projectedIntermediateArrayEscapes(Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    Cell[][][] box = {{a}};
    Cell[][] rows = box[0];
    this.savedRows = rows;
    // The code assigns `this.savedRows` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.savedRows[0][0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  // The intermediate array of the nested initializer stays local and contains only a fresh array.
  @SideEffectsOnly("this")
  void projectedIntermediateArrayStaysLocal() {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    Cell[][][] box = {{a}};
    Cell[][] rows = box[0];
    modifyFirstElement(b);
  }

  // `rows` might hold the intermediate array of the nested initializer or a new array that holds
  // `n`, but neither puts `n` into the array that `a` holds.
  @SideEffectsOnly("this")
  void projectedIntermediateArrayOrUnrelatedArray(boolean flag, Cell n) {
    Cell[] a = {new Cell()};
    Cell[][][] box = {{a}};
    Cell[][] rows = flag ? box[0] : new Cell[][] {{n}};
    modifyFirstElement(a);
  }

  // A store into the intermediate array of the nested initializer replaces the array that `a`
  // holds, but does not change that array's contents.  (The checker reports the store itself,
  // because `rows` is not known to hold a fresh array.)
  @SideEffectsOnly("this")
  void storeIntoProjectedIntermediateArray(Cell[] p) {
    Cell[] a = {new Cell()};
    Cell[][][] box = {{a}};
    Cell[][] rows = box[0];
    // :: error: (purity.incorrect.sideeffectsonly)
    rows[0] = p;
    modifyFirstElement(a);
  }

  // A store into the contents of the intermediate array of the nested initializer might change the
  // contents of the array that `a` holds.
  @SideEffectsOnly("this")
  void deepStoreIntoProjectedIntermediateArray(Cell n) {
    Cell[] a = {new Cell()};
    Cell[][][] box = {{a}};
    Cell[][] rows = box[0];
    // :: error: (purity.incorrect.sideeffectsonly)
    rows[0][0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(a);
  }

  // A read from the intermediate array of the nested initializer might hold the array that `a`
  // holds.
  @SideEffectsOnly("this")
  void readFromProjectedIntermediateArray(Cell n) {
    Cell[] a = {new Cell()};
    Cell[][][] box = {{a}};
    Cell[][] rows = box[0];
    Cell[] row = rows[0];
    // :: error: (purity.incorrect.sideeffectsonly)
    row[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(a);
  }

  // A read through a conditional expression from `box`'s object might be the array that `a` and
  // `b` hold.
  @SideEffectsOnly("this")
  void readRowThroughConditional(Cell n, boolean flag) {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    Cell[][] box = {a};
    Cell[] row = (flag ? box : box)[0];
    // :: error: (purity.incorrect.sideeffectsonly)
    row[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  // The value of the assignment expression is the array that `box` holds, so the read is from
  // `box`'s object.
  @SideEffectsOnly("this")
  void readRowThroughAssignment(Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    Cell[][] box = {a};
    Cell[][] x;
    Cell[] row = (x = box)[0];
    // :: error: (purity.incorrect.sideeffectsonly)
    row[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  // A `null` alternative supplies no array, so the read is from `box`'s object.
  @SideEffectsOnly("this")
  void readRowThroughConditionalWithNull(Cell n, boolean flag) {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    Cell[][] box = {a};
    Cell[] row = (flag ? box : null)[0];
    // :: error: (purity.incorrect.sideeffectsonly)
    row[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  // A pattern binding that tests an element of `box`'s object might be the array that `a` and `b`
  // hold.
  @SideEffectsOnly("this")
  void bindRowFromElement(Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    Object[] box = {a};
    if (box[0] instanceof Cell[] row) {
      // :: error: (purity.incorrect.sideeffectsonly)
      row[0] = n;
    }
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  interface ArrayFactory {
    @SideEffectFree
    Cell[] get();
  }

  ArrayFactory factory;

  // The lambda retains `a`, and the lambda escapes.
  @SideEffectsOnly("this")
  void lambdaRetainsFreshArray(Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    ArrayFactory f = () -> a;
    this.factory = f;
    this.saved = this.factory.get();
    // The code assigns `this.saved` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.saved[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  static class RowHolder {
    Cell[] row;

    @SideEffectFree
    RowHolder() {}

    @SideEffectFree
    Cell[] getRow() {
      return row;
    }
  }

  // The method reference retains `h`, which holds `a`, and the method reference escapes.
  @SideEffectsOnly("this")
  void boundMethodReferenceRetainsReceiver(Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    RowHolder h = new RowHolder();
    h.row = a;
    ArrayFactory f = h::getRow;
    this.factory = f;
    this.saved = this.factory.get();
    // The code assigns `this.saved` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.saved[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  // `row` is the array that `x` and `a` hold, and it escapes.
  @SideEffectsOnly("this")
  void patternBindingEscapes(Cell n) {
    Object x = new Cell[] {new Cell()};
    Cell[] a = (Cell[]) x;
    if (x instanceof Cell[] row) {
      this.saved = row;
      // The code assigns `this.saved` a value that might be a pre-existing object.
      // :: error: (purity.incorrect.sideeffectsonly)
      this.saved[0] = n;
      // :: error: (purity.incorrect.sideeffectsonly)
      modifyFirstElement(a);
    }
  }

  @SideEffectsOnly("this")
  void loopOverArrayInitializerEscapes(Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    for (Cell[] row : new Cell[][] {a}) {
      this.saved = row;
    }
    // The code assigns `this.saved` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.saved[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  @SideEffectsOnly("this")
  void loopOverConditionalEscapes(boolean flag, Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    Cell[][] box = {a};
    for (Cell[] row : flag ? box : new Cell[0][]) {
      this.saved = row;
    }
    // The code assigns `this.saved` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.saved[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  @SideEffectsOnly("this")
  void loopOverEmptyArrayInitializer() {
    Cell[] a = {new Cell()};
    for (Cell[] row : new Cell[][] {}) {
      this.saved = row;
    }
    modifyFirstElement(a);
  }

  // The initializer of a `for` loop is executed once.
  @SideEffectsOnly("this")
  void callInForLoopInitializer(Cell n, boolean flag) {
    Cell[] a = new Cell[1];
    for (install(a, n); flag; ) {
      break;
    }
  }

  static class ArrayResource implements AutoCloseable {
    ArrayHolder holder;
    Cell[] array;

    @SideEffectFree
    ArrayResource() {}

    @Override
    @SideEffectsOnly("this")
    public void close() {
      holder.saved = array;
    }
  }

  // `close()` receives a resource that reaches both a pre-existing object and the array that `a`
  // and `b` hold, so it might publish the array.  The aliasing that `close()` might create is not
  // considered.  But `close()` might modify `n`, which the method stores into an object that is
  // reached through `r.holder`.
  @SideEffectsOnly("this")
  void closePublishesFreshArray(Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    ArrayResource r = new ArrayResource();
    r.holder = this.arrayHolder;
    r.array = a;
    // :: error: (purity.incorrect.sideeffectsonly)
    try (r) {}
    this.arrayHolder.saved[0] = n;
    modifyFirstElement(b);
  }

  static class SharedArrayHolder {
    Cell[] saved;

    static final SharedArrayHolder SHARED = new SharedArrayHolder();

    @SideEffectFree
    SharedArrayHolder() {}

    @Pure
    static SharedArrayHolder shared() {
      return SHARED;
    }
  }

  // A static method's result is not reached through the expression that qualifies the call, so
  // the store publishes the array.
  @SideEffectsOnly({"this", "SharedArrayHolder.class"})
  void freshArrayStoredThroughStaticCall(Cell n) {
    SharedArrayHolder h = new SharedArrayHolder();
    Cell[] a = {new Cell()};
    Cell[] b = a;
    h.shared().saved = a;
    SharedArrayHolder.shared().saved[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  @SideEffectsOnly("#2")
  static void setVal(int v, Cell c) {
    c.val = v;
  }

  // The first call receives the array's length, not the array.
  @SideEffectsOnly("this")
  void arrayLengthIsNotTheArray() {
    Cell[] a = {new Cell()};
    setVal(a.length, this.cell);
    modifyFirstElement(a);
  }

  Node leftNode = new Node();

  Node rightNode = new Node();

  @SideEffectsOnly("this")
  void aliasOfSwitchResults(int tag) {
    Node alias =
        switch (tag) {
          case 0 -> this.leftNode;
          case 1 -> {
            yield this.rightNode;
          }
          default -> null;
        };
    alias.val = 1;
  }

  @SideEffectsOnly("this")
  void aliasOfSwitchResultsUncovered(int tag, Node p) {
    Node alias =
        switch (tag) {
          case 0 -> this.leftNode;
          default -> {
            yield p;
          }
        };
    // :: error: (purity.incorrect.sideeffectsonly)
    alias.val = 1;
  }

  @SideEffectsOnly("this")
  void aliasOfFieldOfConditionalReceiver(boolean flag) {
    Node alias = (flag ? this.leftNode : this.rightNode).next;
    alias.val = 1;
  }

  @SideEffectsOnly("this")
  void aliasOfFieldOfConditionalReceiverUncovered(boolean flag, Node p) {
    Node alias = (flag ? this.leftNode : p).next;
    // :: error: (purity.incorrect.sideeffectsonly)
    alias.val = 1;
  }

  Cell[] leftCells = {new Cell()};

  Cell[] rightCells = {new Cell()};

  @SideEffectsOnly("this")
  void aliasOfElementOfConditionalArray(boolean flag) {
    Cell alias = (flag ? this.leftCells : this.rightCells)[0];
    alias.val++;
  }

  @SideEffectsOnly("this")
  void aliasOfElementOfConditionalArrayUncovered(boolean flag, Cell[] p) {
    Cell alias = (flag ? this.leftCells : p)[0];
    // :: error: (purity.incorrect.sideeffectsonly)
    alias.val++;
  }

  // Every result of the `switch` expression is a new array.
  @SideEffectsOnly("this")
  void freshArraysFromSwitch(int tag) {
    Cell[] a =
        switch (tag) {
          case 0 -> new Cell[1];
          default -> {
            yield new Cell[2];
          }
        };
    a[0] = null;
  }

  @SideEffectsOnly("this")
  void parameterArrayFromSwitch(int tag, Cell[] p) {
    Cell[] a =
        switch (tag) {
          case 0 -> new Cell[1];
          default -> p;
        };
    // :: error: (purity.incorrect.sideeffectsonly)
    a[0] = null;
  }

  @SideEffectsOnly("this")
  void switchResultInArrayCreationArgument(int tag) {
    modifyFirstElement(
        new Cell[] {
          switch (tag) {
            default -> this.cell;
          }
        });
  }

  @SideEffectsOnly("this")
  void switchResultInArrayCreationArgumentUncovered(int tag, Cell n) {
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(
        new Cell[] {
          switch (tag) {
            case 0 -> this.cell;
            default -> n;
          }
        });
  }

  // `c` is an element of the array that `a` holds, not that array, so publishing `c` does not
  // publish the array.
  @SideEffectsOnly("this")
  void elementOfContainedArrayEscapes() {
    Cell[] a = {new Cell()};
    Cell[][] box = {a};
    Cell c = box[0][0];
    this.cell = c;
    modifyFirstElement(a);
  }

  static class Box {
    int counter;
    Cell child;
    static Box global = new Box();

    @SideEffectFree
    Box() {}
  }

  @SideEffectsOnly("#1")
  static void touch(Box b) {
    b.counter++;
  }

  // The store is into the object that the static field holds, not into the object that `b` holds.
  @SideEffectsOnly("Box.class")
  void storeThroughStaticFieldQualifiedByFresh(Cell n) {
    Box b = new Box();
    b.global.child = n;
    touch(b);
  }

  Box savedBoxObject;

  // `view` is the value of a static field, which is not reached through `fresh`.
  @SideEffectsOnly("this")
  void staticFieldReadThroughFresh() {
    Box fresh = new Box();
    Box view = fresh.global;
    this.savedBoxObject = view;
    touch(fresh);
  }

  // Rebinding a parameter does not publish the array.
  @SideEffectsOnly("this")
  void rebindParameterToFreshArray(Cell[] p) {
    Cell[] a = {new Cell()};
    p = a;
    modifyFirstElement(a);
  }

  // After the parameter is rebound, a store through it is a store into the array that `a` holds.
  @SideEffectsOnly("this")
  void storeThroughReboundParameter(Cell[] p, Cell n) {
    Cell[] a = {new Cell()};
    p = a;
    // :: error: (purity.incorrect.sideeffectsonly)
    p[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(a);
  }

  @SideEffectsOnly("this")
  void publishReboundParameter(Cell[] p, Cell n) {
    Cell[] a = {new Cell()};
    p = a;
    this.saved = p;
    // The code assigns `this.saved` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.saved[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(a);
  }

  Object savedObject;

  // The boxed value is not in the contents of any array.
  @SideEffectsOnly("this")
  void boxedElementOfFreshIntGrid() {
    int[] a = {1};
    int[][] grid = {a};
    Object boxed = grid[0][0];
    this.savedObject = boxed;
    modifyInnerIntArray(grid);
  }

  @SideEffectsOnly("this")
  void boxedElementsOfFreshIntGridInLoop() {
    int[] a = {1};
    int[][] grid = {a};
    for (Object boxed : grid[0]) {
      this.savedObject = boxed;
    }
    modifyInnerIntArray(grid);
  }

  int[] savedInts;

  // An `int[]` holds no object, so publishing it does not make its contents unknown.
  @SideEffectsOnly("this")
  void freshIntArrayReadFromFreshGridEscapes() {
    int[] a = {1};
    int[][] box = {a};
    int[] row = box[0];
    this.savedInts = row;
    modifyIntArray(a);
  }

  // A member class of a local class extends a local class that captures `a`.
  @SideEffectsOnly("this")
  void memberOfLocalClassExtendsCapturingClass(Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    class CapturingBase extends RowBase {
      @SideEffectsOnly("this")
      CapturingBase() {
        row = a;
      }
    }
    class Wrapper {
      @SideEffectFree
      Wrapper() {}

      class Child extends CapturingBase {
        @SideEffectsOnly("this")
        Child() {}
      }
    }
    this.savedBox = new Wrapper().new Child();
    // `this.savedBox` is assigned a new object, a field of which might be an object that existed
    // before the call.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.savedBox.row[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  interface LocalFactory<T> {
    @SideEffectFree
    T get();
  }

  LocalFactory<?> savedFactory;

  // The constructor reference creates objects that retain `a`, and the constructor reference
  // escapes.
  @SideEffectsOnly("this")
  void constructorReferenceRetainsCaptures(Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    class Local extends RowBase {
      @SideEffectsOnly("this")
      Local() {
        row = a;
      }
    }
    // The constructor is not `@SideEffectFree`, but `LocalFactory.get` is.
    // :: error: (purity.methodref)
    LocalFactory<Local> f = Local::new;
    this.savedFactory = f;
    this.saved = ((Local) this.savedFactory.get()).row;
    // `this.saved` now holds a value that is read through `this.savedFactory`, which the method
    // reassigned, so `this` does not cover a write through it.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.saved[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  Cell[][] savedGrid;

  // The array dimension is not stored in the new array.
  @SideEffectsOnly("this")
  void arrayDimensionIsNotStored() {
    Cell[] a = {new Cell()};
    Cell[][] box = {new Cell[a.length]};
    this.savedGrid = box;
    modifyFirstElement(a);
  }

  @SideEffectFree
  static Cell[] make(int len) {
    return new Cell[len];
  }

  // `make` receives the array's length, not the array, so `view` is not the array.
  @SideEffectsOnly("this")
  void lengthPassedToFactory() {
    Cell[] a = {new Cell()};
    Cell[] view = make(a.length);
    this.saved = view;
    modifyFirstElement(a);
  }

  // `a` is used only in the condition, not stored.
  @SideEffectsOnly("this")
  void localUsedOnlyInConditionOfStoredValue() {
    Cell[] a = {new Cell()};
    this.saved = a == null ? this.leftCells : this.rightCells;
    modifyFirstElement(a);
  }

  @SideEffectsOnly("this")
  void localStoredByBranchOfConditional(boolean flag, Cell n) {
    Cell[] a = {new Cell()};
    Cell[] b = a;
    this.saved = flag ? a : this.leftCells;
    // The code assigns `this.saved` a value that might be a pre-existing object.
    // :: error: (purity.incorrect.sideeffectsonly)
    this.saved[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  // `wrapper` is a new array, but the object that receives the store, `this.arrayHolder`, existed
  // before the call.
  @SideEffectsOnly("this")
  void freshArrayStoredIntoPermittedObjectInFreshArray(Cell n) {
    ArrayHolder[] wrapper = {this.arrayHolder};
    Cell[] a = {new Cell()};
    Cell[] b = a;
    // :: error: (purity.incorrect.sideeffectsonly)
    wrapper[0].saved = a;
    this.arrayHolder.saved[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
    modifyFirstElement(b);
  }

  class Counter {
    int count;

    @SideEffectFree
    Counter() {}

    @SideEffectsOnly("this")
    void bump() {
      count++;
    }
  }

  // The implicit enclosing instance of the new object is `this`, which the annotation permits to be
  // modified, just as for `this.new Counter()`.
  @SideEffectsOnly("this")
  void freshInnerObject() {
    Counter c = new Counter();
    c.bump();
    Counter d = this.new Counter();
    d.bump();
  }

  @SideEffectsOnly("#1")
  void freshInnerObjectWithUnpermittedEnclosingInstance(Cell p) {
    Counter c = new Counter();
    // :: error: (purity.incorrect.sideeffectsonly)
    c.bump();
  }

  static class TwoCellHolder {
    Cell cell;

    Cell other;
  }

  // `SuperFieldHolder.super.cell` is the field `cell` of `SuperFieldHolder.this`.
  static class SuperFieldHolder extends TwoCellHolder {
    class InHolder {
      @SideEffectsOnly("SuperFieldHolder.this.cell")
      void aliasOfQualifiedSuperField() {
        Cell alias = SuperFieldHolder.super.cell;
        alias.val++;
        Cell otherAlias = SuperFieldHolder.super.other;
        // :: error: (purity.incorrect.sideeffectsonly)
        otherAlias.val++;
      }
    }
  }

  class InnerWithAlias {
    int innerCounter;

    // `AliasedLocalSeonly.this` is the enclosing instance, which is reached through `this`.
    @SideEffectsOnly("this")
    void aliasOfEnclosingInstance() {
      AliasedLocalSeonly alias = AliasedLocalSeonly.this;
      alias.counter++;
      AliasedLocalSeonly.this.counter++;
    }

    // `this` is not reached through the enclosing instance.
    @SideEffectsOnly("AliasedLocalSeonly.this")
    void thisNotReachedThroughEnclosingInstance() {
      // :: error: (purity.incorrect.sideeffectsonly)
      innerCounter++;
    }

    @SideEffectsOnly("AliasedLocalSeonly.this")
    void aliasOfPermittedEnclosingInstance() {
      AliasedLocalSeonly alias = AliasedLocalSeonly.this;
      alias.counter++;
    }

    @SideEffectsOnly("this")
    void aliasOfThis() {
      InnerWithAlias alias = this;
      alias.innerCounter++;
    }

    @SideEffectsOnly("AliasedLocalSeonly.this")
    void bumpEnclosing() {
      counter++;
    }

    // The enclosing instance is reached through `this`.
    @SideEffectsOnly("this")
    void bumpThroughThis() {
      AliasedLocalSeonly.this.counter++;
    }

    // A constructor's permission to modify `this` does not extend to the enclosing instance, which
    // existed before the call, whether the receiver is written as `this` or as an alias of it.
    @SideEffectsOnly("this")
    InnerWithAlias(int i) {
      InnerWithAlias alias = this;
      alias.innerCounter++;
      // :: error: (purity.incorrect.sideeffectsonly)
      this.bumpEnclosing();
      // :: error: (purity.incorrect.sideeffectsonly)
      alias.bumpEnclosing();
      // :: error: (purity.incorrect.sideeffectsonly)
      this.bumpThroughThis();
      // :: error: (purity.incorrect.sideeffectsonly)
      alias.bumpThroughThis();
    }

    @SideEffectsOnly("AliasedLocalSeonly.this")
    InnerWithAlias(String s) {
      InnerWithAlias alias = this;
      alias.bumpEnclosing();
      alias.bumpThroughThis();
    }

    // `alias` might be the object under construction, whose enclosing instance is not reached
    // through `p`.
    @SideEffectsOnly("#1")
    InnerWithAlias(InnerWithAlias p, boolean flag) {
      InnerWithAlias alias = flag ? this : p;
      // :: error: (purity.unknown.sideeffectsonly)
      alias.bumpEnclosing();
    }

    @SideEffectsOnly("this.innerCounter")
    void bumpOwnCounter() {
      innerCounter++;
    }

    // Whichever object `alias` holds, `bumpOwnCounter` modifies a field of that object, which is
    // permitted.  But `bumpThroughThis` might modify the enclosing instance of the object under
    // construction.
    @SideEffectsOnly("#1")
    InnerWithAlias(InnerWithAlias p, int i) {
      InnerWithAlias alias = i > 0 ? this : p;
      alias.bumpOwnCounter();
      // :: error: (purity.incorrect.sideeffectsonly)
      alias.bumpThroughThis();
    }

    // A callee that may modify its argument may modify the argument's enclosing instance, whether
    // the argument is written as `this` or as an alias of it.
    @SideEffectsOnly("this")
    InnerWithAlias(long l) {
      InnerWithAlias alias = this;
      InnerWithAlias alias2 = alias;
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpArgument(this);
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpArgument(alias);
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpArgument(alias2);
      // :: error: (purity.incorrect.sideeffectsonly)
      new ArgumentBumper(alias);
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpFirstArgument(alias);
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpArray(new InnerWithAlias[] {alias});
      InnerWithAlias[] array = {this};
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpArray(array);
    }

    @SideEffectsOnly("AliasedLocalSeonly.this")
    InnerWithAlias(double d) {
      InnerWithAlias alias = this;
      bumpArgument(alias);
      new ArgumentBumper(alias);
      bumpArray(new InnerWithAlias[] {alias});
    }

    // `alias` might be the object under construction, whose enclosing instance is not reached
    // through `p`.
    @SideEffectsOnly("#1")
    InnerWithAlias(InnerWithAlias p, long l) {
      InnerWithAlias alias = l > 0 ? this : p;
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpArgument(alias);
      InnerWithAlias aliasOfP = p;
      bumpArgument(aliasOfP);
    }

    // Whichever object `alias` holds, the annotation permits modifying its enclosing instance.
    @SideEffectsOnly({"#1", "AliasedLocalSeonly.this"})
    InnerWithAlias(InnerWithAlias p, double d) {
      InnerWithAlias alias = d > 0 ? this : p;
      bumpArgument(alias);
    }

    @Pure
    InnerWithAlias self() {
      return this;
    }

    @Pure
    List<Integer> list() {
      return covered;
    }

    // A method call might return the object under construction, whose enclosing instance the
    // constructor's permission to modify `this` does not cover.
    @SideEffectsOnly("this")
    InnerWithAlias(char c) {
      InnerWithAlias alias = self();
      // The next two errors are false positives.  Any assignment, including one that a callee such
      // as `bumpOwnCounter()` might perform, might change which object a call such as `self()`
      // returns, and the check does not consider that `self()` was called before the assignment.
      // :: error: (purity.incorrect.sideeffectsonly)
      alias.innerCounter++;
      // :: error: (purity.incorrect.sideeffectsonly)
      alias.bumpOwnCounter();
      // :: error: (purity.unknown.sideeffectsonly)
      alias.bumpEnclosing();
      // :: error: (purity.incorrect.sideeffectsonly)
      alias.bumpThroughThis();
      // :: error: (purity.unknown.sideeffectsonly)
      self().bumpEnclosing();
      // :: error: (purity.incorrect.sideeffectsonly)
      self().bumpThroughThis();
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpArgument(alias);
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpArgument(self());
    }

    // Likewise if the result of the method call is an element of an array.
    @SideEffectsOnly("this")
    InnerWithAlias(short s) {
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpArray(new InnerWithAlias[] {self()});
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpArray((InnerWithAlias[]) new InnerWithAlias[] {self()});
      InnerWithAlias[] array = {self()};
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpArray(array);
    }

    @SideEffectsOnly("AliasedLocalSeonly.this")
    InnerWithAlias(byte b) {
      bumpArray(new InnerWithAlias[] {self()});
      bumpArray((InnerWithAlias[]) new InnerWithAlias[] {self()});
      InnerWithAlias[] array = {self()};
      bumpArray(array);
    }

    @Pure
    InnerWithAlias choose(InnerWithAlias i) {
      return i;
    }

    // An argument that is a conditional expression might be the object under construction, so a
    // call might return that object.
    @SideEffectsOnly("#1")
    InnerWithAlias(InnerWithAlias p, String s) {
      InnerWithAlias alias = p.choose(s.isEmpty() ? this : p);
      alias.bumpOwnCounter();
      // :: error: (purity.unknown.sideeffectsonly)
      alias.bumpEnclosing();
      // :: error: (purity.unknown.sideeffectsonly)
      p.choose(s.isEmpty() ? this : p).bumpEnclosing();
      InnerWithAlias aliasOfP = p.choose(s.isEmpty() ? p : null);
      // This is a false positive, for the reason that is given in the constructor above.
      // :: error: (purity.incorrect.sideeffectsonly)
      aliasOfP.bumpEnclosing();
    }

    // The type of `list()` is unrelated to the class being constructed, so the call does not return
    // the object under construction.
    @SideEffectsOnly("this")
    InnerWithAlias(float f) {
      List<Integer> alias = list();
      alias.add(1);
    }
  }

  @SideEffectsOnly("#1")
  static void bumpArgument(InnerWithAlias i) {
    i.bumpThroughThis();
  }

  @SideEffectsOnly("#1[0]")
  static void bumpFirstArgument(InnerWithAlias... a) {
    a[0].bumpThroughThis();
  }

  @SideEffectsOnly("#1")
  static void bumpArray(InnerWithAlias[] a) {
    a[0].bumpThroughThis();
  }

  static class ArgumentBumper {
    @SideEffectsOnly("#1")
    ArgumentBumper(InnerWithAlias i) {
      i.bumpThroughThis();
    }
  }

  static class CellOwner {
    Cell owned = new Cell();

    @SideEffectFree
    CellOwner() {}

    @SideEffectFree
    CellOwner(Cell c) {
      this.owned = c;
    }

    class OwnedParent {
      @SideEffectsOnly("CellOwner.this")
      OwnedParent() {
        CellOwner.this.owned.val++;
      }
    }
  }

  // The qualifier of a superclass constructor invocation is a new object, but it might hold an
  // argument of its constructor, which existed before the call.
  static class SuperWithNewCellOwner extends CellOwner.OwnedParent {
    @SideEffectsOnly("this")
    SuperWithNewCellOwner() {
      (new CellOwner()).super();
    }

    @SideEffectsOnly("this")
    SuperWithNewCellOwner(Cell n) {
      // :: error: (purity.incorrect.sideeffectsonly)
      (new CellOwner(n)).super();
    }

    @SideEffectsOnly("#1")
    SuperWithNewCellOwner(Cell n, int i) {
      (new CellOwner(n)).super();
    }
  }

  class ClosesEnclosing implements AutoCloseable {
    @Override
    @SideEffectsOnly("this")
    public void close() {
      AliasedLocalSeonly.this.counter++;
    }

    // The implicit call to `close()` on an alias of the object under construction may modify the
    // enclosing instance, as an explicit call may.
    @SideEffectsOnly("this")
    ClosesEnclosing() {
      ClosesEnclosing alias = this;
      // :: error: (purity.incorrect.sideeffectsonly)
      try (alias) {}
      // :: error: (purity.incorrect.sideeffectsonly)
      alias.close();
    }

    @SideEffectsOnly("AliasedLocalSeonly.this")
    ClosesEnclosing(int i) {
      ClosesEnclosing alias = this;
      try (alias) {}
      alias.close();
    }
  }
}
