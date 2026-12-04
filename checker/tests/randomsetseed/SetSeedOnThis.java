import java.util.Random;
import org.checkerframework.checker.randomsetseed.qual.SettableSeed;

public class SetSeedOnThis extends Random {

  // In a constructor, `this` has the type of the constructor's result.
  @SettableSeed
  SetSeedOnThis() {
    super();
    setSeed(1);
    this.setSeed(2);
  }

  SetSeedOnThis(long seed) {
    super(seed);
    // :: error: (method.invocation)
    setSeed(1);
  }

  void reset() {
    // :: error: (method.invocation)
    setSeed(42);
  }

  void resetSettable(@SettableSeed SetSeedOnThis this) {
    setSeed(42);
  }
}
