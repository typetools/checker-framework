import org.checkerframework.checker.testchecker.ainfer.qual.AinferSibling1;
import org.checkerframework.framework.qual.EnsuresQualifier;

// Inference infers postconditions about parameters (written "#1"), about the receiver ("this"), and
// about static fields.  In each method below, a call to `becomeSibling1` refines a parameter, the
// receiver, or a static field to `@AinferSibling1`.  Inference infers a postcondition about an
// expression whose type is relevant, but it infers no postcondition about one whose type is
// irrelevant.  The goal file shows that inference writes only the postconditions about relevant
// parameters, receivers, and static fields.
//
// `ParameterAndReceiverContracts` and `Irrelevant` are irrelevant, because neither is a subtype or
// supertype of any type in the checker's `@RelevantJavaTypes`.  `String` and `RelevantReceiver`
// are relevant, because they are subtypes of `CharSequence`.  `String[]` is irrelevant, because
// the checker's `@RelevantJavaTypes` lists no array type.
public class ParameterAndReceiverContracts {

  @SuppressWarnings("contracts.postcondition") // establish ground truth
  @EnsuresQualifier(expression = "#1", qualifier = AinferSibling1.class)
  static void becomeSibling1(Object arg) {}

  static class Irrelevant {}

  void irrelevantParameter(Irrelevant i) {
    becomeSibling1(i);
  }

  void relevantParameter(String s) {
    becomeSibling1(s);
  }

  void irrelevantArrayParameter(String[] a) {
    becomeSibling1(a);
  }

  void irrelevantReceiver() {
    becomeSibling1(this);
  }

  static Irrelevant irrelevantStaticField;

  static String relevantStaticField;

  static void irrelevantStaticFieldPostcondition() {
    becomeSibling1(irrelevantStaticField);
  }

  static void relevantStaticFieldPostcondition() {
    becomeSibling1(relevantStaticField);
  }

  abstract static class RelevantReceiver implements CharSequence {
    void relevantReceiver() {
      becomeSibling1(this);
    }
  }
}
