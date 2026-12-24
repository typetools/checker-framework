// Test that a `default:` group that is not the last group of a switch falls through to the next
// group.

public class SwitchDefaultFallthrough {

  void defaultFirst(int i) {
    String s = "x";
    switch (i) {
      default:
        s = null;
      case 1:
        // :: error: [dereference.of.nullable]
        s.length();
    }
  }

  void defaultInMiddle(int i) {
    String s = "x";
    switch (i) {
      case 1:
        break;
      default:
        s = null;
      case 2:
        // :: error: [dereference.of.nullable]
        s.length();
    }
  }

  // Control falls through from `case 1` to `case 2`, via `default`.
  void emptyDefault(int i) {
    String s = "x";
    switch (i) {
      case 1:
        s = null;
      default:
      case 2:
        // :: error: [dereference.of.nullable]
        s.length();
    }
  }

  // The `default:` group does not fall through.
  void defaultBreaks(int i) {
    String s = "x";
    switch (i) {
      default:
        s = null;
        break;
      case 1:
        s.length();
    }
    // :: error: [dereference.of.nullable]
    s.length();
  }

  // The `default:` group reaches the end of the switch only via `case 1`.
  void nextGroupReassigns(int i) {
    String s = "x";
    switch (i) {
      default:
        s = null;
      case 1:
        s = "y";
    }
    s.length();
  }
}
