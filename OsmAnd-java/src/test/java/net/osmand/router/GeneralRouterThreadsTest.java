package net.osmand.router;

import static org.junit.Assert.assertEquals;

import net.osmand.router.GeneralRouter.RouteDataObjectAttribute;
import net.osmand.shared.routing.GeneralRouterProfile;

import org.junit.Test;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * The routers built from one parent share its rules and its table of tag values. Routes are calculated
 * in several threads on a server, and they have to read the same values as in one.
 */
public class GeneralRouterThreadsTest {

	private static final int THREADS = 8;
	private static final int VALUES = 3000;

	@Test
	public void testTagValuesOfOneThread() throws Exception {
		checkTagValues(1);
	}

	@Test
	public void testTagValuesOfSeveralThreads() throws Exception {
		for (int round = 0; round < 10; round++) {
			checkTagValues(THREADS);
		}
	}

	/** the routers meet the same new tag values at the same time, as routes over one map do */
	private void checkTagValues(int threads) throws Exception {
		GeneralRouter parent = new GeneralRouter(GeneralRouterProfile.CAR, new LinkedHashMap<>());
		parent.getObjContext(RouteDataObjectAttribute.ROAD_SPEED).registerNewRule("$maxweight", null);
		List<int[]> idsByThread = inThreads(threads, () -> {
			GeneralRouter router = parent.build(new HashMap<>());
			int[] ids = new int[VALUES];
			for (int i = 0; i < VALUES; i++) {
				ids[i] = router.registerTagValueAttribute("maxweight", String.valueOf(i));
				assertEquals("maxweight=" + i, i, speed(router, ids[i]), 0);
			}
			return ids;
		});
		GeneralRouter router = parent.build(new HashMap<>());
		for (int i = 0; i < VALUES; i++) {
			for (int[] ids : idsByThread) {
				assertEquals("id of maxweight=" + i, i, ids[i]);
			}
			assertEquals("maxweight=" + i, i, speed(router, i), 0);
		}
	}

	@Test
	public void testSharedRulesInSeveralThreads() throws Exception {
		GeneralRouter parent = new GeneralRouter(GeneralRouterProfile.CAR, new LinkedHashMap<>());
		GeneralRouter.RouteAttributeEvalRule both = parent.getObjContext(RouteDataObjectAttribute.ROAD_SPEED)
				.registerNewRule("1", null);
		both.registerAndTagValueCondition("highway", "primary", false);
		both.registerAndTagValueCondition("toll", "yes", false);
		parent.getObjContext(RouteDataObjectAttribute.ROAD_SPEED).registerNewRule("$maxweight", null)
				.registerMaxExpression("$maxweight", "2", null);
		int primary = parent.registerTagValueAttribute("highway", "primary");
		int toll = parent.registerTagValueAttribute("toll", "yes");
		int three = parent.registerTagValueAttribute("maxweight", "3"), four = parent.registerTagValueAttribute("maxweight", "4");
		inThreads(THREADS, () -> {
			GeneralRouter router = parent.build(new HashMap<>());
			for (int i = 0; i < 200_000; i++) {
				assertEquals(1, speed(router, primary, toll), 0);
				assertEquals(3, speed(router, primary, three), 0);
				assertEquals(4, speed(router, toll, four), 0);
			}
			return null;
		});
	}

	private static float speed(GeneralRouter router, int... ids) {
		BitSet types = new BitSet();
		for (int id : ids) {
			types.set(id);
		}
		return router.getObjContext(RouteDataObjectAttribute.ROAD_SPEED).evaluateFloat(types, -1);
	}

	private static <T> List<T> inThreads(int threads, Callable<T> task) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(threads);
		try {
			CyclicBarrier start = new CyclicBarrier(threads);
			List<Future<T>> futures = new ArrayList<>();
			for (int i = 0; i < threads; i++) {
				futures.add(pool.submit(() -> {
					start.await();
					return task.call();
				}));
			}
			List<T> results = new ArrayList<>();
			for (Future<T> f : futures) {
				results.add(f.get());
			}
			return results;
		} finally {
			pool.shutdownNow();
		}
	}
}
