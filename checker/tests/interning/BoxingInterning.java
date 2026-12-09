import org.checkerframework.checker.interning.qual.Interned;

// Per JLS 5.1.7, boxing yields a cached object for:
//  * a boolean
//  * a byte
//  * a char in the range '\u0000' to '\u007f', if it is the value of a constant expression
//  * a short, int, or long in the range -128..127 inclusive, if it is the value of a constant
//    expression
// The Interning Checker treats each other boxed value as not interned, even one whose run-time
// value is in the range:  https://github.com/typetools/checker-framework/issues/766

public class BoxingInterning {

  void needsInterned(@Interned Object arg) {}

  void nonConstants() {

    boolean aprimitive = true;
    needsInterned(aprimitive);
    @Interned Boolean aboxed = aprimitive;

    byte bprimitive = 5;
    needsInterned(bprimitive);
    @Interned Byte bboxed = bprimitive;

    char cprimitive = 'a';
    // :: error: [argument]
    needsInterned(cprimitive);
    // :: error: [assignment]
    @Interned Character cboxed = cprimitive;

    char cprimitive2 = (char) 0x2202;
    // :: error: [argument]
    needsInterned(cprimitive2);
    // :: error: [assignment]
    @Interned Character cboxed2 = cprimitive2;

    short dprimitive = 5;
    // :: error: [argument]
    needsInterned(dprimitive);
    // :: error: [assignment]
    @Interned Short dboxed = dprimitive;

    short dprimitive2 = 500;
    // :: error: [argument]
    needsInterned(dprimitive2);
    // :: error: [assignment]
    @Interned Short dboxed2 = dprimitive2;

    int eprimitive = 5;
    // :: error: [argument]
    needsInterned(eprimitive);
    // :: error: [assignment]
    @Interned Integer eboxed = eprimitive;

    int eprimitive2 = 500;
    // :: error: [argument]
    needsInterned(eprimitive2);
    // :: error: [assignment]
    @Interned Integer eboxed2 = eprimitive2;

    long fprimitive = 5;
    // :: error: [argument]
    needsInterned(fprimitive);
    // :: error: [assignment]
    @Interned Long fboxed = fprimitive;

    long fprimitive2 = 500;
    // :: error: [argument]
    needsInterned(fprimitive2);
    // :: error: [assignment]
    @Interned Long fboxed2 = fprimitive2;

    float g = (float) 3.14;
    // :: error: [argument]
    needsInterned(g);
    // :: error: [assignment]
    @Interned Float gboxed = g;

    double h = 3.14;
    // :: error: [argument]
    needsInterned(h);
    // :: error: [assignment]
    @Interned Double hboxed = h;
  }

  void constants() {

    final char cprimitive = 'a';
    needsInterned(cprimitive);
    @Interned Character cboxed = cprimitive;

    final char cprimitive2 = (char) 0x2202;
    // :: error: [argument]
    needsInterned(cprimitive2);
    // :: error: [assignment]
    @Interned Character cboxed2 = cprimitive2;

    final short dprimitive = 5;
    needsInterned(dprimitive);
    @Interned Short dboxed = dprimitive;

    final short dprimitive2 = 500;
    // :: error: [argument]
    needsInterned(dprimitive2);
    // :: error: [assignment]
    @Interned Short dboxed2 = dprimitive2;

    final int eprimitive = 5;
    needsInterned(eprimitive);
    @Interned Integer eboxed = eprimitive;

    final int eprimitive2 = 500;
    // :: error: [argument]
    needsInterned(eprimitive2);
    // :: error: [assignment]
    @Interned Integer eboxed2 = eprimitive2;

    final long fprimitive = 5;
    needsInterned(fprimitive);
    @Interned Long fboxed = fprimitive;

    final long fprimitive2 = 500;
    // :: error: [argument]
    needsInterned(fprimitive2);
    // :: error: [assignment]
    @Interned Long fboxed2 = fprimitive2;

    final double h = 3.14;
    // :: error: [argument]
    needsInterned(h);
    // :: error: [assignment]
    @Interned Double hboxed = h;
  }
}
