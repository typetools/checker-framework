import org.checkerframework.checker.regex.qual.Regex;

// An array initializer, some of whose elements have a type, such as `Integer` or `Thread`, that is
// irrelevant to the Regex Checker, and whose component type, `Object`, is relevant.  Every element
// contributes to the component's qualifier, regardless of the order of the elements.
public class ArrayInitializerBoxing {
  void irrelevantLast() {
    var os = new Object[] {"a", 1};
    // :: error: [assignment]
    @Regex Object o = os[0];
    os[1] = "(";
  }

  void irrelevantFirst() {
    var os = new Object[] {1, "a"};
    // :: error: [assignment]
    @Regex Object o = os[1];
    os[0] = "(";
  }

  void nullLast() {
    var os = new Object[] {1, null};
    os[1] = "(";
  }

  void nullFirst() {
    var os = new Object[] {null, 1};
    os[0] = "(";
  }

  // The string representation of an irrelevant element might not be a regular expression.
  void notBoxed() {
    var os = new Object[] {new Thread("("), "a"};
    // :: error: [assignment]
    @Regex Object o = os[0];
  }

  void objectLast(@Regex StringBuilder regex, Object obj) {
    var os = new Object[] {regex, obj};
    // :: error: [assignment]
    @Regex CharSequence cs = (CharSequence) os[1];
  }

  void objectFirst(@Regex StringBuilder regex, Object obj) {
    var os = new Object[] {obj, regex};
    // :: error: [assignment]
    @Regex CharSequence cs = (CharSequence) os[0];
  }

  void onlyRelevant() {
    var os = new Object[] {"a", "b"};
    @Regex Object o = os[0];
  }
}
