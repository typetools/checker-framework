import org.checkerframework.checker.interning.qual.Interned;

// A cast that boxes a primitive yields a value that is not interned, even though every primitive
// is.  The exception is boolean, for which boxing returns a cached object.
public class BoxingByCastNotInterned {
  void boxByCast(int i, boolean bool) {
    // :: error: [assignment]
    @Interned Integer x = (Integer) i;
    // :: error: [assignment]
    @Interned Object o = (Object) i;
    @Interned Boolean b = (Boolean) bool;
  }
}
