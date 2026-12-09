import org.checkerframework.checker.signedness.qual.SignedPositive;

// A cast to a primitive type unboxes a boxed operand, and then widens it.  Widening a char to a
// long yields a @SignedPositive value.
public class CastUnboxingWidening {

  void unboxAndWiden(Character c) {
    @SignedPositive long l = (long) c;
  }
}
