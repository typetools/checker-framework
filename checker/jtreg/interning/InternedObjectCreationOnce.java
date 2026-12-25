/*
 * @test
 * @summary Test that "interned.object.creation" is reported once for each class instance creation,
 *     even though both the creation and the expression that contains it validate the type.  The test
 *     uses -Awarns because javac suppresses a second error, but not a second warning, at a position.
 *
 * @compile/ref=InternedObjectCreationOnce.goal -XDrawDiagnostics -Anomsgtext -processor org.checkerframework.checker.interning.InterningChecker -Awarns InternedObjectCreationOnce.java
 */

import org.checkerframework.checker.interning.qual.InternMethod;
import org.checkerframework.checker.interning.qual.Interned;

public class InternedObjectCreationOnce {

  static @Interned class C {
    // The constructor result is @UnknownInterned by default, even though the class is @Interned.
    C() {}

    @InternMethod
    C intern() {
      throw new Error();
    }
  }

  void unparenthesized() {
    Object x = new C();
  }

  void parenthesized() {
    Object x = (new C());
  }

  C id(Object o) {
    throw new Error();
  }

  // The result of `id` is immediately interned, but its argument is not.
  void argument() {
    id(new C()).intern();
  }

  void ok() {
    Object x = new C().intern();
    Object y = (new C()).intern();
  }
}
