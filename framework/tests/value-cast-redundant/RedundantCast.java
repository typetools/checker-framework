// Tests that a cast whose type is the full range of its Java type is still checked for redundancy.
public class RedundantCast {

  void redundant(double d) {
    // :: warning: (cast.redundant)
    int i = (int) (int) d;
    // :: warning: (cast.redundant)
    byte b = (byte) (byte) d;
  }

  void notRedundant(double d) {
    int i = (int) d;
    long l = (long) (int) d;
  }
}
