import java.util.List;
import java.util.Random;
import org.checkerframework.checker.seed.qual.Seedable;

public class SeedGenerics {

  static void listOfSeedable(List<@Seedable Random> seedables, List<Random> randoms) {
    seedables.get(0).setSeed(1);
    // :: error: [method.invocation]
    randoms.get(0).setSeed(1);
    seedables.add(new Random());
    // :: error: [argument]
    seedables.add(randoms.get(0));
  }
}
