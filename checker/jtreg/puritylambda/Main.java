/*
 * @test
 * @summary Test that a purity error about a lambda's body names the method whose purity annotation
 * requires the purity that the body lacks.
 *
 * @compile/fail/ref=PurityErrorCount.goal -XDrawDiagnostics -processor org.checkerframework.checker.tainting.TaintingChecker -AcheckPurityAnnotations PurityErrorCount.java
 */

public class Main {}
