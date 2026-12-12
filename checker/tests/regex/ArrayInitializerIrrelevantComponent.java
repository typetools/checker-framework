import org.checkerframework.checker.regex.qual.Regex;

// An array initializer whose component type is irrelevant to the Regex Checker, but whose
// initializers' types are relevant.  The inferred component type does not depend on the order of
// the initializers.  A cast observes the component's qualifier, because `@Regex` is not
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
}
