// A constructor might store the object under construction in a field or in an array.  The
// constructor's permission to modify `this` does not extend to the enclosing instances of that
// object, no matter how the constructor refers to it.

import java.util.List;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class StoredThisSeonly {

  int count;

  @SideEffectsOnly("#1")
  static void bumpAll(Inner[] inners) {
    inners[0].bumpThroughThis();
  }

  @SideEffectsOnly("#1")
  static void bumpArgument(Inner inner) {
    inner.bumpThroughThis();
  }

  @SideEffectsOnly("#1")
  static void edit(Object o) {}

  @Pure
  static List<Inner> listOf(Inner inner) {
    return inner.list;
  }

  static class Node {

    int val;

    Node next;

    @SideEffectFree
    Node() {}

    @SideEffectsOnly("this")
    void bump() {
      val++;
    }
  }

  class Inner {

    int own;

    Inner self;

    Inner[] inners;

    Inner[][] rows;

    List<Inner> list;

    Node node;

    @SideEffectsOnly("StoredThisSeonly.this")
    void bumpOuter() {
      count++;
    }

    @SideEffectsOnly("this")
    void bumpThroughThis() {
      count++;
    }

    @SideEffectsOnly("this.own")
    void bumpOwn() {
      own++;
    }

    @Pure
    Inner[] wrap(Inner i) {
      return i.inners;
    }

    // The object is stored in a field.
    @SideEffectsOnly("this")
    Inner(int i) {
      self = this;
      Inner alias = self;
      alias.own++;
      // This is a false positive.  The check treats the assignment to `self` as possibly changing
      // which object a callee reaches through `self`, even though the assigned value is `this`.
      // :: error: (purity.incorrect.sideeffectsonly)
      alias.bumpOwn();
      // :: error: (purity.unknown.sideeffectsonly)
      alias.bumpOuter();
      // :: error: (purity.incorrect.sideeffectsonly)
      alias.bumpThroughThis();
      // :: error: (purity.unknown.sideeffectsonly)
      self.bumpOuter();
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpArgument(self);
    }

    // The object is stored in an array that a local variable holds.
    @SideEffectsOnly("this")
    Inner(long l) {
      inners = new Inner[1];
      Inner[] alias = inners;
      alias[0] = this;
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpAll(alias);
      // :: error: (purity.unknown.sideeffectsonly)
      alias[0].bumpOuter();
    }

    // The object is stored in an array that a field holds.
    @SideEffectsOnly("this")
    Inner(char c) {
      inners = new Inner[1];
      inners[0] = this;
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpAll(inners);
    }

    // The object is stored in an array through an alias of the field that holds the array.
    @SideEffectsOnly("this")
    Inner(short s) {
      inners = new Inner[1];
      Inner[] alias = inners;
      alias[0] = this;
      Inner receiver = inners[0];
      // :: error: (purity.unknown.sideeffectsonly)
      receiver.bumpOuter();
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpAll(inners);
    }

    // The object is stored in an array that is an element of another array.
    @SideEffectsOnly("this")
    Inner(byte b) {
      rows = new Inner[1][1];
      Inner[] row = rows[0];
      // This is a false positive.  The check treats the assignment to `rows` as possibly changing
      // which array `rows[0]` denotes to one that existed before the call.
      // :: error: (purity.incorrect.sideeffectsonly)
      row[0] = this;
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpAll(rows[0]);
    }

    // Only one of the arrays that `choice` might refer to holds the object.
    @SideEffectsOnly("this")
    Inner(boolean flag, int i) {
      Inner[] clean = new Inner[1];
      Inner[] holding = new Inner[] {this};
      Inner[] choice = flag ? clean : holding;
      bumpAll(clean);
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpAll(holding);
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpAll(choice);
    }

    // The store through `choice` might store the object in either array.
    @SideEffectsOnly("this")
    Inner(boolean flag, long l) {
      Inner[] a = new Inner[1];
      Inner[] b = new Inner[1];
      Inner[] choice = flag ? a : b;
      choice[0] = this;
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpAll(a);
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpAll(b);
    }

    // Assigning an array that holds the object to a field does not store the object in any other
    // array that the field might refer to.
    @SideEffectsOnly("this")
    Inner(boolean flag, char c) {
      Inner[] clean = new Inner[1];
      Inner[] holding = new Inner[] {this};
      inners = flag ? clean : holding;
      bumpAll(clean);
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpAll(holding);
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpAll(inners);
    }

    // The store through the field might store the object in either array.
    @SideEffectsOnly("this")
    Inner(boolean flag, short s) {
      Inner[] a = new Inner[1];
      Inner[] b = new Inner[1];
      inners = flag ? a : b;
      inners[0] = this;
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpAll(a);
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpAll(b);
    }

    // The object is stored in an array through an alias that is related to the field that holds the
    // array by a variable whose type is not an array type.
    @SideEffectsOnly("this")
    Inner(Object unused) {
      inners = new Inner[1];
      Object o = inners;
      Inner[] alias = (Inner[]) o;
      alias[0] = this;
      Inner receiver = inners[0];
      // :: error: (purity.unknown.sideeffectsonly)
      receiver.bumpOuter();
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpAll((Inner[]) o);
    }

    // The array holds the object, but `p`, which is another element of the array, does not.
    @SideEffectsOnly("#1")
    Inner(Object p, int i) {
      Object[] a = new Object[2];
      a[0] = this;
      a[1] = p;
      edit(p);
      Object[] initialized = new Object[] {null, p};
      initialized[0] = this;
      edit(p);
    }

    // The object is stored in an array that is an element of another array, and that a variable
    // whose type is not an array type also holds.
    @SideEffectsOnly("this")
    Inner(Object unused, long l) {
      Object row = new Inner[1];
      rows = new Inner[1][];
      rows[0] = (Inner[]) row;
      // This is a false positive, as in `Inner(byte)`.
      // :: error: (purity.incorrect.sideeffectsonly)
      rows[0][0] = this;
      // :: error: (purity.incorrect.sideeffectsonly)
      edit(row);
    }

    // The `this` of a local class is not the object under construction, so there is no
    // `purity.unknown.sideeffectsonly` error.  The error is a false positive.  The check treats the
    // assignments to `node` and `node.next` as possibly changing which objects a callee reaches
    // through `node.next`, even though the assigned values are new objects.
    @SideEffectsOnly("this")
    Inner(float f) {
      class Local extends Node {
        Local() {
          next = this;
        }
      }
      node = new Node();
      node.next = new Node();
      // :: error: (purity.incorrect.sideeffectsonly)
      node.next.bump();
    }

    // The `this` of a lambda, and a qualified `this`, are the object under construction.
    @SideEffectsOnly("this")
    Inner(boolean flag) {
      Runnable r = () -> self = this;
      // :: error: (purity.unknown.sideeffectsonly)
      self.bumpOuter();
    }

    @SideEffectsOnly("this")
    Inner(String s) {
      class Local {
        void store() {
          self = Inner.this;
        }
      }
      // :: error: (purity.unknown.sideeffectsonly)
      self.bumpOuter();
    }

    // A method call might return an array that holds its argument.
    @SideEffectsOnly("#1")
    Inner(Inner p) {
      Inner[] a = p.wrap(this);
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpAll(a);
      Inner[] ofP = p.wrap(p);
      bumpAll(ofP);
    }

    // The variable of an enhanced `for` loop is explicitly assigned the object.
    @SideEffectsOnly("this")
    Inner(Inner[] input) {
      for (Inner item : input) {
        item = this;
        self = item;
      }
      Inner alias = self;
      // This is a false positive, as in `Inner(int)`.
      // :: error: (purity.incorrect.sideeffectsonly)
      alias.bumpOwn();
      // :: error: (purity.unknown.sideeffectsonly)
      alias.bumpOuter();
    }

    // The loop assigns the object to its variable.
    @SideEffectsOnly("this")
    Inner(int i, long l) {
      for (Inner item : new Inner[] {this}) {
        self = item;
      }
      Inner alias = self;
      // :: error: (purity.unknown.sideeffectsonly)
      alias.bumpOuter();
    }

    // The loop iterates over a variable that holds an array that holds the object.
    @SideEffectsOnly("this")
    Inner(int i, char c) {
      Inner[] holding = new Inner[1];
      holding[0] = this;
      for (Inner item : holding) {
        self = item;
      }
      // :: error: (purity.unknown.sideeffectsonly)
      self.bumpOuter();
    }

    // The loop iterates over an Iterable that holds the object.
    @SideEffectsOnly("this")
    Inner(int i, short s) {
      for (Inner item : listOf(this)) {
        self = item;
      }
      // :: error: (purity.unknown.sideeffectsonly)
      self.bumpOuter();
    }

    // The object is stored, through the loop variable, in an array that is an element of `matrix`.
    @SideEffectsOnly("this")
    Inner(int i, byte b) {
      Inner[][] matrix = new Inner[1][1];
      for (Inner[] row : matrix) {
        // The loop variable is not known to hold a new array.
        // :: error: (purity.incorrect.sideeffectsonly)
        row[0] = this;
      }
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpAll(matrix[0]);
    }

    // The loop variable never holds the object.
    @SideEffectsOnly({"this", "#1"})
    Inner(Inner[] input, int i) {
      for (Inner item : input) {
        self = item;
      }
      bumpAll(input);
      // This is a false positive.  The check treats the assignment to `self` as possibly changing
      // which object `self` denotes to one whose modification is not permitted.
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpArgument(self);
    }

    // The annotation permits modification of the enclosing instance.  The errors are false
    // positives.  The check treats an assignment to a field as possibly changing which objects a
    // callee reaches through the field, even though the assigned value is `this` or a new array.
    @SideEffectsOnly("StoredThisSeonly.this")
    Inner(double d) {
      self = this;
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpArgument(self);
      inners = new Inner[1];
      inners[0] = this;
      // :: error: (purity.incorrect.sideeffectsonly)
      bumpAll(inners);
    }
  }
}
