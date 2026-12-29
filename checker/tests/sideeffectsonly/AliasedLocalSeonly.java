// A local variable that is assigned only expressions that the `@SideEffectsOnly` annotation covers
// is an alias of them, so modifying the variable's value is covered too.

import java.util.ArrayList;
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
  void traversalWithNullInitializedLocal(Node x) {
    // `prev` holds `null` or a node that is reached through `this`.
    Node prev = null;
    Node cur = this.head;
    while (cur != null) {
      prev = cur;
      cur = cur.next;
    }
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
    // The alias holds the list that `this.covered` referred to on entry to the method.  That list
    // was reachable from `this`, so modifying it is covered even after the field is reassigned.
    List<Integer> alias = this.covered;
    this.covered = new ArrayList<>();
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
    // alias of `this.coveredArray`.
    Object[] alias = this.coveredArray;
    alias[0] = uncoveredObject;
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
    // `a` is a new array, but it holds `n`, which existed before the call.  Therefore, the checker
    // does not treat `a` as fresh.
    Cell[] a = new Cell[1];
    // :: error: (purity.incorrect.sideeffectsonly)
    a[0] = n;
    // :: error: (purity.incorrect.sideeffectsonly)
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

  static class CellHolder {
    Cell cell;

    Cell other;
  }

  // `Holder.super.cell` is the field `cell` of `Holder.this`.
  static class Holder extends CellHolder {
    class InHolder {
      @SideEffectsOnly("Holder.this.cell")
      void aliasOfQualifiedSuperField() {
        Cell alias = Holder.super.cell;
        alias.val++;
        Cell otherAlias = Holder.super.other;
        // :: error: (purity.incorrect.sideeffectsonly)
        otherAlias.val++;
      }
    }
  }

  int counter;

  class InnerWithAlias {
    int innerCounter;

    // `AliasedLocalSeonly.this` is the enclosing instance, which is reached through `this`.
    @SideEffectsOnly("this")
    void aliasOfEnclosingInstance() {
      AliasedLocalSeonly alias = AliasedLocalSeonly.this;
      alias.counter++;
      AliasedLocalSeonly.this.counter++;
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
      alias.innerCounter++;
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
