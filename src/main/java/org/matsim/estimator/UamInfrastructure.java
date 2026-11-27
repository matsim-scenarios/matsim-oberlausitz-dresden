package org.matsim.estimator;

import org.apache.commons.lang3.tuple.Pair;
import org.locationtech.jts.geom.Geometry;
import org.matsim.api.core.v01.Coord;
import org.matsim.api.core.v01.Id;
import org.matsim.api.core.v01.TransportMode;
import org.matsim.api.core.v01.network.Link;
import org.matsim.api.core.v01.network.Network;
import org.matsim.api.core.v01.network.Node;
import org.matsim.application.options.ShpOptions;
import org.matsim.core.network.NetworkUtils;
import org.matsim.core.network.algorithms.MultimodalNetworkCleaner;
import org.matsim.core.utils.geometry.CoordUtils;
import org.matsim.core.utils.geometry.geotools.MGC;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Builds the uam infrastructure (vertiports and the network they are connected by) for the Oberlausitz/Dresden
 * scenario. The uam is imitated by drt, therefore the flying links allow drt as their only mode.
 */
public final class UamInfrastructure {
	// the region names correspond to the GEN attribute of the service area shape file
	private static final String DRESDEN = "Dresden";
	private static final String BERLIN = "Berlin";
	private static final String LEIPZIG = "Leipzig";
	private static final String HALLE = "Halle (Saale)";
	private static final String CHEMNITZ = "Chemnitz";
	private static final String ERFURT = "Erfurt";
	private static final String ZWICKAU = "Zwickau";
	private static final String GOERLITZ = "Görlitz";
	private static final String BAUTZEN = "Bautzen";
	private static final String HOYERSWERDA = "Hoyerswerda";
	private static final String SENFTENBERG = "Senftenberg";
	private static final String LUEBBENAU = "Lübbenau/Spreewald";

	private UamInfrastructure() {
	}

	/**
	 * Adds the uam infrastructure to the given network: the flying links between the vertiports of every connected pair
	 * of regions, and drt as an allowed mode on the car links within the service area. Afterwards the drt subnetwork is
	 * cleaned, i.e. only its largest strongly connected cluster is kept.
	 *
	 * @param serviceAreaShp                shape file of the service regions, one feature per region
	 * @param vertiportsLocationsPerRegions the vertiports of each region, keyed by the region name
	 * @param connections                   the pairs of regions between which the vertiports are connected by air
	 */
	public static void prepareUamNetwork(Network network, String serviceAreaShp, Map<String, Set<Coord>> vertiportsLocationsPerRegions,
										 Set<Pair<String, String>> connections) {
		// connect the broken road in Leipzig
		Node brokenRoadEnd1 = network.getNodes().get(Id.createNodeId("25986968"));
		Node brokenRoadEnd2 = network.getNodes().get(Id.createNodeId("1100446935"));
		double brokenRoadLength = CoordUtils.calcEuclideanDistance(brokenRoadEnd1.getCoord(), brokenRoadEnd2.getCoord());

		Link repairedLink1 = NetworkUtils.createLink(Id.createLinkId("leipzig-repaired-link-1"), brokenRoadEnd1, brokenRoadEnd2, network, brokenRoadLength, 6.2475, 3000, 2);
		repairedLink1.setAllowedModes(Set.of(TransportMode.bike, TransportMode.car, "longDistanceFreight", TransportMode.ride));
		repairedLink1.getAttributes().putAttribute("allowed_speed", 8.33);
		repairedLink1.getAttributes().putAttribute("hbefa_road_type", "URB/Trunk-City/50");
		repairedLink1.getAttributes().putAttribute("name", "Jahnallee - Lützner Straße");
		repairedLink1.getAttributes().putAttribute("type", "highway.primary");
		network.addLink(repairedLink1);

		Link repairedLink2 = NetworkUtils.createLink(Id.createLinkId("leipzig-repaired-link-2"), brokenRoadEnd2, brokenRoadEnd1, network, brokenRoadLength, 6.2475, 3000, 2);
		repairedLink2.setAllowedModes(Set.of(TransportMode.bike, TransportMode.car, "longDistanceFreight", TransportMode.ride));
		repairedLink2.getAttributes().putAttribute("allowed_speed", 8.33);
		repairedLink2.getAttributes().putAttribute("hbefa_road_type", "URB/Trunk-City/50");
		repairedLink2.getAttributes().putAttribute("name", "Jahnallee - Lützner Straße");
		repairedLink2.getAttributes().putAttribute("type", "highway.primary");
		network.addLink(repairedLink2);

		Set<Node> relevantNodes = new HashSet<>();
		for (Node node : network.getNodes().values()) {
			Set<Link> linksConnectedToNode = new HashSet<>();
			linksConnectedToNode.addAll(node.getOutLinks().values());
			linksConnectedToNode.addAll(node.getInLinks().values());
			for (Link link : linksConnectedToNode) {
				if (link.getAllowedModes().contains(TransportMode.car)) {
					relevantNodes.add(node);
					break;
				}
			}
		}

		// step 1. build UAM flying network (connect)
		int counter = 0;
		for (Pair<String, String> connection : connections) {
			for (Coord coord1 : vertiportsLocationsPerRegions.get(connection.getLeft())) {
				for (Coord coord2 : vertiportsLocationsPerRegions.get(connection.getRight())) {
					Node node1 = getClosestNode(coord1, relevantNodes);
					Node node2 = getClosestNode(coord2, relevantNodes);
					assert node1 != null;
					assert node2 != null;
					assert !node1.getCoord().equals(node2.getCoord());

					double distance = CoordUtils.calcEuclideanDistance(node1.getCoord(), node2.getCoord());

					Link link1 = NetworkUtils.createLink(Id.createLinkId("uam-link-" + counter), node1, node2, network, distance, 200 / 3.6, 3600, 1);
					link1.setAllowedModes(Set.of(TransportMode.drt));
					network.addLink(link1);
					counter++;

					Link link2 = NetworkUtils.createLink(Id.createLinkId("uam-link-" + counter), node2, node1, network, distance, 200 / 3.6, 3600, 1);
					link2.setAllowedModes(Set.of(TransportMode.drt));
					network.addLink(link2);
					counter++;
				}
			}
		}

		// step 2. add ground transport to the uam network
		ShpOptions shp = new ShpOptions(serviceAreaShp, "EPSG:25832", null);
		Geometry serviceArea = shp.getGeometry();
		for (Link link : network.getLinks().values()) {
			if (link.getAllowedModes().contains(TransportMode.car)) {
				if (MGC.coord2Point(link.getToNode().getCoord()).within(serviceArea) && MGC.coord2Point(link.getFromNode().getCoord()).within(serviceArea)) {
					Set<String> updatedAllowedModes = new HashSet<>(link.getAllowedModes());
					updatedAllowedModes.add(TransportMode.drt);
					link.setAllowedModes(updatedAllowedModes);
				}
			}
		}

		// step 3. clean the uam network
		new MultimodalNetworkCleaner(network).run(Set.of(TransportMode.drt));
	}

	/**
	 * Prepares the Oberlausitz/Dresden uam network with the vertiports and connections defined in this class.
	 *
	 * @param serviceArea shape file of the service regions, one feature per region
	 */
	public static void prepareDresdenOberlaustizUamNetwork(Network network, String serviceArea) {
		Set<Pair<String, String>> connections = UamInfrastructure.prepareConnections();
		Map<String, Set<Coord>> vertiportLocationsPerRegions = UamInfrastructure.prepareVertiportsLocationsPerRegions(network);
		UamInfrastructure.prepareUamNetwork(network, serviceArea, vertiportLocationsPerRegions, connections);
	}

	private static Map<String, Set<Coord>> prepareVertiportsLocationsPerRegions(Network network) {
		Map<String, Set<Coord>> vertiportsLocationsPerRegions = new HashMap<>();

		// Dresden: 5 vertiports spread over the city, two of them in the centre on each side of the Elbe
		vertiportsLocationsPerRegions.put(DRESDEN, new HashSet<>());
		// DD Hbf (Altstadt)
		vertiportsLocationsPerRegions.get(DRESDEN).add(getNodeCoord(network, "11768490"));
		// DD Albertplatz (Neustadt)
		vertiportsLocationsPerRegions.get(DRESDEN).add(getNodeCoord(network, "24969766"));
		// DD Striesen (east)
		vertiportsLocationsPerRegions.get(DRESDEN).add(getNodeCoord(network, "255191198"));
		// DD Gorbitz (west)
		vertiportsLocationsPerRegions.get(DRESDEN).add(getNodeCoord(network, "21637789"));
		// DD Klotzsche / airport (north)
		vertiportsLocationsPerRegions.get(DRESDEN).add(getNodeCoord(network, "8203775056"));

		// Berlin: 4 vertiports spread over the city
		vertiportsLocationsPerRegions.put(BERLIN, new HashSet<>());
		// B Hbf (Mitte)
		vertiportsLocationsPerRegions.get(BERLIN).add(getNodeCoord(network, "26871994"));
		// B Zoologischer Garten (City West)
		vertiportsLocationsPerRegions.get(BERLIN).add(getNodeCoord(network, "27537749"));
		// B Lichtenberg (east)
		vertiportsLocationsPerRegions.get(BERLIN).add(getNodeCoord(network, "506663980"));
		// B Suedkreuz (south)
		vertiportsLocationsPerRegions.get(BERLIN).add(getNodeCoord(network, "3410997346"));

		// Leipzig: 3 vertiports
		vertiportsLocationsPerRegions.put(LEIPZIG, new HashSet<>());
		// L city centre, east of Augustusplatz
		vertiportsLocationsPerRegions.get(LEIPZIG).add(getNodeCoord(network, "254599114"));
		// L Lindenau / Gruenau (west)
		vertiportsLocationsPerRegions.get(LEIPZIG).add(getNodeCoord(network, "9656788461"));
		// L Eutritzsch / Gohlis (north)
		vertiportsLocationsPerRegions.get(LEIPZIG).add(getNodeCoord(network, "2627696255"));

		// Chemnitz: 2 vertiports
		vertiportsLocationsPerRegions.put(CHEMNITZ, new HashSet<>());
		// C city centre
		vertiportsLocationsPerRegions.get(CHEMNITZ).add(getNodeCoord(network, "3888083281"));
		// C Rabenstein / Siegmar (west)
		vertiportsLocationsPerRegions.get(CHEMNITZ).add(getNodeCoord(network, "5461280289"));

		// Halle (Saale): city centre, close to the Markt
		vertiportsLocationsPerRegions.put(HALLE, new HashSet<>());
		vertiportsLocationsPerRegions.get(HALLE).add(getNodeCoord(network, "990524426"));

		// Erfurt: city centre
		vertiportsLocationsPerRegions.put(ERFURT, new HashSet<>());
		vertiportsLocationsPerRegions.get(ERFURT).add(getNodeCoord(network, "292273459"));

		// Zwickau: city centre, close to the Hauptmarkt
		vertiportsLocationsPerRegions.put(ZWICKAU, new HashSet<>());
		vertiportsLocationsPerRegions.get(ZWICKAU).add(getNodeCoord(network, "1745255278"));

		// Goerlitz: city centre, close to Goerlitz Hbf
		vertiportsLocationsPerRegions.put(GOERLITZ, new HashSet<>());
		vertiportsLocationsPerRegions.get(GOERLITZ).add(getNodeCoord(network, "25641326"));

		// Bautzen: city centre, west of the Hauptmarkt
		vertiportsLocationsPerRegions.put(BAUTZEN, new HashSet<>());
		vertiportsLocationsPerRegions.get(BAUTZEN).add(getNodeCoord(network, "3658804317"));

		// Hoyerswerda: HY Altstadt (city centre)
		vertiportsLocationsPerRegions.put(HOYERSWERDA, new HashSet<>());
		vertiportsLocationsPerRegions.get(HOYERSWERDA).add(getNodeCoord(network, "1701429426"));

		// Senftenberg: city centre, close to the Markt
		vertiportsLocationsPerRegions.put(SENFTENBERG, new HashSet<>());
		vertiportsLocationsPerRegions.get(SENFTENBERG).add(getNodeCoord(network, "1629464058"));

		// Luebbenau/Spreewald: city centre
		vertiportsLocationsPerRegions.put(LUEBBENAU, new HashSet<>());
		vertiportsLocationsPerRegions.get(LUEBBENAU).add(getNodeCoord(network, "1490708101"));

		return vertiportsLocationsPerRegions;
	}

	 static Set<Pair<String, String>> prepareConnections() {
		Set<Pair<String, String>> connections = new HashSet<>();
		// Connection between Dresden and other bubbles
		connections.add(Pair.of(DRESDEN, BERLIN));
		connections.add(Pair.of(DRESDEN, LEIPZIG));
		connections.add(Pair.of(DRESDEN, HALLE));
		connections.add(Pair.of(DRESDEN, CHEMNITZ));
		connections.add(Pair.of(DRESDEN, ERFURT));
		connections.add(Pair.of(DRESDEN, ZWICKAU));
		connections.add(Pair.of(DRESDEN, GOERLITZ));
		connections.add(Pair.of(DRESDEN, BAUTZEN));
		connections.add(Pair.of(DRESDEN, HOYERSWERDA));
		connections.add(Pair.of(DRESDEN, SENFTENBERG));
		connections.add(Pair.of(DRESDEN, LUEBBENAU));
		// Connection not linked to Dresden
//		connections.add(Pair.of(LEIPZIG, CHEMNITZ));
//		connections.add(Pair.of(GOERLITZ, BAUTZEN));
//		connections.add(Pair.of(BAUTZEN, HOYERSWERDA));
		return connections;
	}

	private static Coord getNodeCoord(Network network, String nodeId) {
		Node node = network.getNodes().get(Id.createNodeId(nodeId));
		if (node == null) {
			throw new IllegalArgumentException("Vertiport node " + nodeId + " does not exist in the network. " +
				"Please check whether the correct network file is used.");
		}
		return node.getCoord();
	}

	private static Node getClosestNode(Coord coord, Set<Node> relevantNodes) {
		Node nearestNode = null;
		double minDistance = Double.POSITIVE_INFINITY;

		for (Node node : relevantNodes) {
			double dist = CoordUtils.calcEuclideanDistance(coord, node.getCoord());
			if (dist < minDistance) {
				nearestNode = node;
				minDistance = dist;
			}
		}
		return nearestNode;
	}

}

