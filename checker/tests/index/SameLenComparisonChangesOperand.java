// An operand of a length comparison must not be related to the other operand if the comparison
// changes the operand's value after evaluating it.  For example, if i is 12, then after the
// comparison in changedLater, s is "ab3" but "x" + i is "x3".

import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class SameLenComparisonChangesOperand {

  void changedLater(int i, String s) {
    if (("x" + i).length() == (s = "ab" + (i = 3)).length()) {
      String u = "x" + i;
      for (int k = 0; k < s.length(); k++) {
        // :: error: (argument)
        u.charAt(k);
      }
    }
  }

  void unchanged(int i, String s) {
    if (("x" + i).length() == s.length()) {
      String u = "x" + i;
      for (int k = 0; k < s.length(); k++) {
        u.charAt(k);
      }
    }
  }

  // After the assignment, s + "x" is one character longer than t.
  void changedInAssignment(String s, String t) {
    if ((s = s + "x").length() == t.length()) {
      String u = s + "x";
      for (int k = 0; k < u.length(); k++) {
        // :: error: (argument)
        t.charAt(k);
      }
    }
  }

  void unchangedInAssignment(String s, String t, String v) {
    if ((s = v + "x").length() == t.length()) {
      String u = v + "x";
      for (int k = 0; k < u.length(); k++) {
        t.charAt(k);
      }
    }
  }

  static class Holder {
    String text = "";
  }

  static Holder current = new Holder();

  // Not side-effect-free.
  static String swap() {
    current = new Holder();
    return "";
  }

  // The `+=` evaluates `current` before it evaluates `swap()`, which reassigns `current`.  So the
  // assignment stores into the `text` field of the old `current`.  (A string conversion cannot
  // reassign `current` this way:  the analysis assumes that every `toString()` method is
  // side-effect-free, like `Object.toString()`.)
  void compoundAssignmentReassignsReceiver(String peer) {
    if ((current.text += swap()).length() == peer.length()) {
      for (int k = 0; k < peer.length(); k++) {
        // :: error: (argument)
        current.text.charAt(k);
      }
    }
  }

  static class Box {
    String text = "";

    @Override
    public String toString() {
      return text;
    }
  }

  // Not side-effect-free.
  static String setText(Box box, String t) {
    box.text = t;
    return t;
  }

  // The string conversion of `box` calls `box.toString()`, whose result the call to `setText`
  // changes.  So after the comparison, "p" + box might be longer than s.
  void changedByToString(Box box, String s) {
    if (("p" + box).length() == (s = setText(box, "abc")).length()) {
      String u = "p" + box;
      for (int k = 0; k < u.length(); k++) {
        // :: error: (argument)
        s.charAt(k);
      }
    }
  }

  // The string conversion of `i` calls `Integer.toString()`, whose result the call to `setText`
  // does not change, because an `Integer` is immutable.
  <T extends Integer> void unchangedByToStringOfTypeVariable(Box box, T i, String s) {
    if (("p" + i).length() == (s = setText(box, "abc")).length()) {
      String u = "p" + i;
      for (int k = 0; k < u.length(); k++) {
        s.charAt(k);
      }
    }
  }

  // Every value of `T` is a `String`, whose string conversion does not call a `toString()` method
  // that might read the heap.
  <T extends String> void unchangedByStringTypeVariable(Box box, T v, String s) {
    if (("p" + v).length() == (s = setText(box, "abc")).length()) {
      String u = "p" + v;
      for (int k = 0; k < u.length(); k++) {
        s.charAt(k);
      }
    }
  }

  void unchangedByToString(Box box, String s, String t) {
    if (("p" + box).length() == (s = t).length()) {
      String u = "p" + box;
      for (int k = 0; k < u.length(); k++) {
        s.charAt(k);
      }
    }
  }

  int[] slot = new int[3];

  // Not side-effect-free.
  int[] reset() {
    slot = new int[1];
    return new int[3];
  }

  @SideEffectsOnly("this.slot")
  int[] resetOnlySlot() {
    slot = new int[1];
    return new int[3];
  }

  // When `peer` is evaluated, its type is `@SameLen("slot")`, but then the call reassigns `slot`.
  void callReassignsPeerInAnnotation(int[] peer) {
    slot = peer;
    if (peer.length == reset().length) {
      for (int k = 0; k < peer.length; k++) {
        // :: error: (array.access.unsafe.high)
        slot[k] = 0;
      }
    }
  }

  void sideEffectsOnlyCallReassignsPeerInAnnotation(int[] peer) {
    slot = peer;
    if (peer.length == resetOnlySlot().length) {
      for (int k = 0; k < peer.length; k++) {
        // :: error: (array.access.unsafe.high)
        slot[k] = 0;
      }
    }
  }

  // The call reassigns `slot`, but not `peer`, whose length is the one that was compared.
  void callReassignsOperandButNotPeer(int[] peer, int[] result) {
    slot = peer;
    if (slot.length == (result = resetOnlySlot()).length) {
      for (int k = 0; k < peer.length; k++) {
        result[k] = 0;
      }
    }
  }
}
