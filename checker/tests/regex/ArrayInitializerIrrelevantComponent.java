import org.checkerframework.checker.regex.qual.Regex;

// An array initializer whose component type is irrelevant to the Regex Checker, but at least one of
// whose initializers has a relevant type.  The inferred component type does not depend on the order
// of the initializers.  A cast observes the component's qualifier, because `@Regex` is not
// applicable to `Appendable`.
public class ArrayInitializerIrrelevantComponent {
  void plainFirst(StringBuilder plain, @Regex StringBuilder regex) {
    var as = new Appendable[] {plain, regex};
    // :: error: [assignment]
    @Regex StringBuilder s = (StringBuilder) as[1];
  }

  void regexFirst(StringBuilder plain, @Regex StringBuilder regex) {
    var as = new Appendable[] {regex, plain};
    // :: error: [assignment]
    @Regex StringBuilder s = (StringBuilder) as[0];
  }

  void bothRegex(@Regex StringBuilder regex1, @Regex StringBuilder regex2) {
    var as = new Appendable[] {regex1, regex2};
    @Regex StringBuilder s = (StringBuilder) as[0];
  }

  // An `Appendable` might be a `StringBuilder` that is not a regular expression.
  void irrelevantLast(@Regex StringBuilder regex, Appendable a) {
    var as = new Appendable[] {regex, a};
    // :: error: [assignment]
    @Regex StringBuilder s = (StringBuilder) as[1];
  }

  void irrelevantFirst(@Regex StringBuilder regex, Appendable a) {
    var as = new Appendable[] {a, regex};
    // :: error: [assignment]
    @Regex StringBuilder s = (StringBuilder) as[0];
  }

  // A `FinalAppendable` is never a value of a relevant type, so it does not contribute.
  void neverRelevant(@Regex StringBuilder regex, FinalAppendable f) {
    var as1 = new Appendable[] {regex, f};
    @Regex StringBuilder s1 = (StringBuilder) as1[0];
    var as2 = new Appendable[] {f, regex};
    @Regex StringBuilder s2 = (StringBuilder) as2[1];
  }

  static final class FinalAppendable implements Appendable {
    @Override
    public Appendable append(CharSequence csq) {
      return this;
    }

    @Override
    public Appendable append(CharSequence csq, int start, int end) {
      return this;
    }

    @Override
    public Appendable append(char c) {
      return this;
    }
  }
}
