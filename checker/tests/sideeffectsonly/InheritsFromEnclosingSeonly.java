// An inner class that extends its enclosing class has two objects of the enclosing class's type:
// `this` and the enclosing instance.  `@SideEffectsOnly` checking distinguishes them.

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class InheritsFromEnclosingSeonly {

  static class Cell {
    int val;

    @SideEffectFree
    Cell() {}
  }

  int counter;

  Cell cell;

  Cell[] cells = new Cell[1];

  List<String> list = new ArrayList<>();

  @SideEffectFree
  InheritsFromEnclosingSeonly() {}

  @SideEffectsOnly("this")
  InheritsFromEnclosingSeonly(int i) {
    counter = i;
  }

  @Pure
  Cell getCell() {
    return cell;
  }

  @SideEffectsOnly("#1")
  static void bumpCell(Cell c) {
    c.val++;
  }

  @SideEffectsOnly("#1")
  static void bumpFirst(Cell[] a) {
    a[0].val++;
  }

  static class CellBumper {
    @SideEffectsOnly("#1")
    CellBumper(Cell c) {
      c.val++;
    }
  }

  @SideEffectsOnly("#1[0]")
  static void bumpFirstCell(Cell[] a) {
    a[0].val++;
  }

  @SideEffectsOnly("this")
  void bumpOuter() {
    counter++;
  }

  @SideEffectsOnly("this.cell")
  void editCell() {
    cell.val++;
  }

  @Pure
  Cell pick(InheritsFromEnclosingSeonly o) {
    return o.cell;
  }

  @Pure
  Cell at(int i) {
    return cells[i];
  }

  class Inner extends InheritsFromEnclosingSeonly {
    @SideEffectFree
    Inner() {}

    // `super(i)` modifies the object under construction, not the enclosing instance.
    @SideEffectsOnly("this")
    Inner(int i) {
      super(i);
    }

    // A constructor may modify the object under construction, but not the enclosing instance, which
    // existed before the call.  That is so even though the enclosing instance's class is a
    // superclass of the class of the object under construction.
    @SideEffectsOnly("this")
    Inner(Cell unused) {
      counter = 1;
      this.counter = 1;
      super.counter = 1;
      // :: error: (purity.incorrect.sideeffectsonly)
      InheritsFromEnclosingSeonly.this.counter = 1;
      // :: error: (purity.incorrect.sideeffectsonly)
      InheritsFromEnclosingSeonly.this.cell.val++;
    }

    @SideEffectsOnly("#1")
    Inner(Cell allowed, int unused) {
      counter = 1;
      // :: error: (purity.incorrect.sideeffectsonly)
      InheritsFromEnclosingSeonly.this.counter = 1;
    }

    @SideEffectsOnly("this.counter")
    Inner(Cell unused1, boolean unused2) {
      counter = 1;
      // :: error: (purity.incorrect.sideeffectsonly)
      InheritsFromEnclosingSeonly.this.counter = 1;
    }

    @SideEffectsOnly("InheritsFromEnclosingSeonly.this")
    Inner(Cell unused1, String unused2) {
      counter = 1;
      InheritsFromEnclosingSeonly.this.counter = 1;
    }

    // The inherited annotation's `this` is the receiver of this method, not the enclosing instance.
    @Override
    void editCell() {
      this.cell.val++;
      cell.val++;
      // :: error: (purity.incorrect.sideeffectsonly)
      InheritsFromEnclosingSeonly.this.cell.val++;
    }

    // `counter` is inherited, so it is a field of `this`, not of the enclosing instance.
    @SideEffectsOnly("this")
    void bumpInherited() {
      counter++;
      this.counter++;
      super.counter++;
    }

    // An unqualified call to an inherited method is a call on `this`, not on the enclosing
    // instance.
    @SideEffectsOnly("this")
    void callInherited() {
      bumpOuter();
      this.bumpOuter();
    }

    @SideEffectsOnly("InheritsFromEnclosingSeonly.this")
    void callInheritedWithEnclosingInstancePermitted() {
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpOuter();
      InheritsFromEnclosingSeonly.this.bumpOuter();
    }

    // A call on `super` is a call on `this`, not on the enclosing instance.
    @SideEffectsOnly("this")
    void callSuper() {
      super.bumpOuter();
    }

    @SideEffectsOnly("InheritsFromEnclosingSeonly.this")
    void callSuperWithEnclosingInstancePermitted() {
      // :: error: (purity.incorrect.sideeffectsonly)
      super.bumpOuter();
    }

    // `super.counter` in the annotation is a field of `this`, not of the enclosing instance.
    @SideEffectsOnly("super.counter")
    void bumpSuperCounter() {
      counter++;
      this.counter++;
      super.counter++;
    }

    @SideEffectsOnly("super.counter")
    void bumpEnclosingCounterWithSuperCounterPermitted() {
      // :: error: (purity.incorrect.sideeffectsonly)
      InheritsFromEnclosingSeonly.this.counter++;
    }

    @SideEffectsOnly("InheritsFromEnclosingSeonly.this.counter")
    void bumpSuperCounterWithEnclosingCounterPermitted() {
      // :: error: (purity.incorrect.sideeffectsonly)
      super.counter++;
    }

    // A local variable that holds the enclosing instance does not hold `this`.
    @SideEffectsOnly("this.counter")
    void assignEnclosingCounterThroughAlias() {
      InheritsFromEnclosingSeonly target = InheritsFromEnclosingSeonly.this;
      // :: error: (purity.incorrect.sideeffectsonly)
      target.counter = 1;
    }

    @SideEffectsOnly("this.counter")
    void assignCounterThroughAliasOfThis() {
      InheritsFromEnclosingSeonly target = this;
      target.counter = 1;
    }

    @SideEffectsOnly("this.pick(InheritsFromEnclosingSeonly.this)")
    void pickEnclosingInstance() {
      this.pick(InheritsFromEnclosingSeonly.this).val++;
    }

    @SideEffectsOnly("this.pick(InheritsFromEnclosingSeonly.this)")
    void aliasOfPickEnclosingInstance() {
      Cell a = this.pick(InheritsFromEnclosingSeonly.this);
      a.val++;
    }

    // A copy of an alias is an alias too.
    @SideEffectsOnly("this.pick(InheritsFromEnclosingSeonly.this)")
    void copyOfAliasOfPickEnclosingInstance() {
      Cell a = this.pick(InheritsFromEnclosingSeonly.this);
      Cell b = a;
      b.val++;
    }

    @SideEffectsOnly("this.pick(InheritsFromEnclosingSeonly.this)")
    void copyOfAliasOfPickThis() {
      Cell a = this.pick(this);
      Cell b = a;
      // :: error: (purity.incorrect.sideeffectsonly)
      b.val++;
    }

    @SideEffectsOnly("this.pick(InheritsFromEnclosingSeonly.this)")
    void aliasOfPickThis() {
      Cell a = this.pick(this);
      // :: error: (purity.incorrect.sideeffectsonly)
      a.val++;
    }

    // `this.pick(this)` might be a different cell than the one that the annotation lists.
    @SideEffectsOnly("this.pick(InheritsFromEnclosingSeonly.this)")
    void pickThis() {
      // :: error: (purity.incorrect.sideeffectsonly)
      this.pick(this).val++;
    }

    // The enclosing instance is reached through `this`.
    @SideEffectsOnly("this")
    void bumpEnclosing() {
      InheritsFromEnclosingSeonly.this.counter++;
    }

    @SideEffectsOnly("InheritsFromEnclosingSeonly.this")
    void bumpThisPermittingEnclosing() {
      // :: error: (purity.incorrect.sideeffectsonly)
      this.counter++;
    }

    // An unqualified inherited field is a field of `this`, wherever it appears.
    @SideEffectsOnly("this.list")
    void inheritedFieldAsReceiver() {
      list.add("x");
      this.list.add("x");
      super.list.add("x");
      // :: error: (purity.incorrect.sideeffectsonly)
      InheritsFromEnclosingSeonly.this.list.add("x");
    }

    @SideEffectsOnly("InheritsFromEnclosingSeonly.this.list")
    void inheritedFieldAsReceiverPermittingEnclosing() {
      // :: error: (purity.incorrect.sideeffectsonly)
      list.add("x");
      InheritsFromEnclosingSeonly.this.list.add("x");
    }

    @SideEffectsOnly("this.cell")
    void inheritedFieldAsArgument() {
      bumpCell(cell);
      new CellBumper(cell);
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpCell(InheritsFromEnclosingSeonly.this.cell);
      // :: error: (purity.incorrect.sideeffectsonly)
      new CellBumper(InheritsFromEnclosingSeonly.this.cell);
    }

    @SideEffectsOnly("InheritsFromEnclosingSeonly.this.cell")
    void inheritedFieldAsArgumentPermittingEnclosing() {
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpCell(cell);
      // :: error: (purity.incorrect.sideeffectsonly)
      new CellBumper(cell);
    }

    // An unqualified inherited field is a field of `this`, even as an element of a new array.
    @SideEffectsOnly("this.cell")
    void inheritedFieldInNewArray() {
      bumpFirstCell(new Cell[] {cell});
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpFirstCell(new Cell[] {InheritsFromEnclosingSeonly.this.cell});
    }

    @SideEffectsOnly("InheritsFromEnclosingSeonly.this.cell")
    void inheritedFieldInNewArrayPermittingEnclosing() {
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpFirstCell(new Cell[] {cell});
      bumpFirstCell(new Cell[] {InheritsFromEnclosingSeonly.this.cell});
    }

    @SideEffectsOnly("InheritsFromEnclosingSeonly.this.cell")
    void inheritedFieldInModifiedNewArrayPermittingEnclosing() {
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpFirst(new Cell[] {cell});
      bumpFirst(new Cell[] {InheritsFromEnclosingSeonly.this.cell});
    }

    @SideEffectsOnly("this.cells")
    void elementOfInheritedFieldAsArgument() {
      bumpCell(cells[0]);
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpCell(InheritsFromEnclosingSeonly.this.cells[0]);
    }

    // An unqualified call to an inherited method is a call on `this`, wherever it appears.
    @SideEffectsOnly("this.getCell()")
    void inheritedCallAsArgument() {
      bumpCell(getCell());
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpCell(InheritsFromEnclosingSeonly.this.getCell());
    }

    // This is a separate method because a store such as `getCell().val++` might change the result
    // of
    // another call to `getCell()`.
    @SideEffectsOnly("this.getCell()")
    void inheritedCallInAssignmentTarget() {
      getCell().val++;
    }

    // In an annotation too, an unqualified call to an inherited method is a call on `this`.
    @SideEffectsOnly("getCell()")
    void inheritedUnqualifiedCall() {
      bumpCell(getCell());
      bumpCell(this.getCell());
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpCell(InheritsFromEnclosingSeonly.this.getCell());
    }

    // Each store is in a separate method, for the same reason as in
    // `inheritedCallInAssignmentTarget`.
    @SideEffectsOnly("getCell()")
    void inheritedUnqualifiedCallInAssignmentTarget() {
      getCell().val++;
    }

    @SideEffectsOnly("getCell()")
    void inheritedCallOnThisInAssignmentTarget() {
      this.getCell().val++;
    }

    @SideEffectsOnly("getCell()")
    void enclosingCallInAssignmentTarget() {
      // :: error: (purity.incorrect.sideeffectsonly)
      InheritsFromEnclosingSeonly.this.getCell().val++;
    }

    @SideEffectsOnly("this.pick(this)")
    void inheritedCallWithArguments() {
      bumpCell(pick(this));
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpCell(pick(InheritsFromEnclosingSeonly.this));
    }

    // An unqualified inherited field is a field of `this`, even as an operand of an operator.
    @SideEffectsOnly("this.at(InheritsFromEnclosingSeonly.this.counter + 1)")
    void enclosingFieldAsOperand() {
      this.at(InheritsFromEnclosingSeonly.this.counter + 1).val++;
    }

    @SideEffectsOnly("this.at(InheritsFromEnclosingSeonly.this.counter + 1)")
    void inheritedFieldAsOperand() {
      // :: error: (purity.incorrect.sideeffectsonly)
      this.at(counter + 1).val++;
    }

    @SideEffectsOnly("this.at(this.counter + 1)")
    void inheritedFieldAsOperandPermittingThis() {
      this.at(counter + 1).val++;
    }
  }

  // An unqualified call to a method of the enclosing class, which this class does not inherit, is a
  // call on the enclosing instance, in an annotation as in a method body.
  class NotInheriting {
    int own;

    @SideEffectsOnly("getCell()")
    void bumpEnclosingCell() {
      bumpCell(getCell());
      bumpCell(InheritsFromEnclosingSeonly.this.getCell());
    }

    // Each store is in a separate method, because a store might change the result of another call
    // to
    // `getCell()`.
    @SideEffectsOnly("getCell()")
    void enclosingUnqualifiedCallInAssignmentTarget() {
      getCell().val++;
    }

    @SideEffectsOnly("getCell()")
    void enclosingQualifiedCallInAssignmentTarget() {
      InheritsFromEnclosingSeonly.this.getCell().val++;
    }

    @SideEffectsOnly("getCell()")
    void bumpOwn() {
      // :: error: (purity.incorrect.sideeffectsonly)
      own++;
    }
  }

  static class CellHolder {
    Cell cell;

    Cell other;
  }

  // `Holder.super.cell` is the field `cell` of `Holder.this`.
  static class Holder extends CellHolder {
    class InHolder {
      @SideEffectsOnly("Holder.this.cell")
      void bumpQualifiedSuperField() {
        Holder.super.cell.val++;
        // :: error: (purity.incorrect.sideeffectsonly)
        Holder.super.other.val++;
      }
    }
  }

  static class CounterParent {
    int n;
    int[] array;

    @Pure
    final int[] getArray() {
      return array;
    }

    @SideEffectFree
    CounterParent() {}

    @SideEffectsOnly("this")
    void bump() {
      n++;
    }
  }

  interface DefaultBumper {
    @SideEffectsOnly("this")
    default void bumpDefault() {}
  }

  // The receiver of `CounterChild.super.bump()` is `CounterChild.this`.
  static class CounterChild extends CounterParent implements DefaultBumper {
    @SideEffectsOnly("this")
    void bumpViaOwnQualifiedSuper() {
      CounterChild.super.bump();
      DefaultBumper.super.bumpDefault();
    }

    @SideEffectsOnly("#1")
    void bumpViaOwnQualifiedSuperNotPermitted(int[] a) {
      // :: error: (purity.incorrect.sideeffectsonly)
      CounterChild.super.bump();
      // :: error: (purity.incorrect.sideeffectsonly)
      DefaultBumper.super.bumpDefault();
    }

    class InCounterChild extends CounterParent implements DefaultBumper {
      @SideEffectsOnly("CounterChild.this")
      void bumpViaQualifiedSuper() {
        CounterChild.super.bump();
        // :: error: (purity.incorrect.sideeffectsonly)
        super.bump();
      }

      @SideEffectsOnly("CounterChild.this.n")
      void bumpViaQualifiedSuperNotPermitted() {
        // :: error: (purity.incorrect.sideeffectsonly)
        CounterChild.super.bump();
      }

      // A qualified `super` that names an interface denotes `this`, even though the enclosing class
      // also implements the interface.
      @SideEffectsOnly("this.n")
      void bumpViaInterfaceNotPermitted() {
        // :: error: (purity.incorrect.sideeffectsonly)
        DefaultBumper.super.bumpDefault();
      }

      @SideEffectsOnly("CounterChild.this")
      void bumpViaInterfacePermittingEnclosing() {
        // :: error: (purity.incorrect.sideeffectsonly)
        DefaultBumper.super.bumpDefault();
      }

      @SideEffectsOnly("this")
      void bumpViaInterface() {
        DefaultBumper.super.bumpDefault();
      }

      // `CounterChild.super.getArray()` is reached through `CounterChild.this`, not through the
      // class `CounterChild`.
      @SideEffectsOnly("CounterChild")
      void writeViaQualifiedSuperGetter() {
        int[] a = CounterChild.super.getArray();
        // :: error: (purity.incorrect.sideeffectsonly)
        a[0]++;
      }

      @SideEffectsOnly("CounterChild.this")
      void writeViaQualifiedSuperGetterPermitted() {
        int[] a = CounterChild.super.getArray();
        a[0]++;
      }

      // A constructor may modify the object under construction, but not its enclosing instance.
      @SideEffectsOnly("this")
      InCounterChild() {
        // :: error: (purity.incorrect.sideeffectsonly)
        CounterChild.super.bump();
      }
    }
  }
}
