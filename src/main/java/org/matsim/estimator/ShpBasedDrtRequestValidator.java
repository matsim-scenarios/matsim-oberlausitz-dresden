package org.matsim.estimator;

import org.apache.commons.lang3.tuple.Pair;
import org.geotools.api.feature.simple.SimpleFeature;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.Point;
import org.matsim.api.core.v01.Coord;
import org.matsim.application.options.ShpOptions;
import org.matsim.contrib.dvrp.passenger.PassengerRequest;
import org.matsim.contrib.dvrp.passenger.PassengerRequestValidator;
import org.matsim.core.utils.geometry.geotools.MGC;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.matsim.contrib.dvrp.passenger.DefaultPassengerRequestValidator.EQUAL_FROM_LINK_AND_TO_LINK_CAUSE;
import static org.matsim.estimator.UamInfrastructure.prepareConnections;

/**
 * In addition to the DefaultPassengerRequestValidator, we also check if the trip is allowed.
 * A trip is allowed if only if it is travelling between two service regions that are connected to each other.
 */
public class ShpBasedDrtRequestValidator implements PassengerRequestValidator {
	private static final String TRIP_NOT_ALLOWED = "trip_not_allowed";
	private final ShpOptions shp;
	private final Map<String, Geometry> serviceRegions;
	// for each region, the regions it can be reached from/to, i.e. both directions of every connection
	private final Map<String, Set<String>> connectedRegions;

	public ShpBasedDrtRequestValidator(ShpOptions shp) {
		this.shp = shp;
		this.serviceRegions = getServiceRegions();
		this.connectedRegions = getConnectedRegions();
	}

	private Map<String, Geometry> getServiceRegions() {
		Map<String, Geometry> serviceRegions = new HashMap<>();
		for (SimpleFeature feature : shp.readFeatures()) {
			if (feature.getDefaultGeometry() instanceof Geometry geometry) {
				serviceRegions.put(feature.getAttribute("GEN").toString(), geometry);
			}
		}
		return serviceRegions;
	}

	private Map<String, Set<String>> getConnectedRegions() {
		Map<String, Set<String>> connectedRegions = new HashMap<>();
		for (Pair<String, String> connection : prepareConnections()) {
			for (String region : Set.of(connection.getLeft(), connection.getRight())) {
				if (!serviceRegions.containsKey(region)) {
					throw new IllegalArgumentException("Region \"" + region + "\" of connection " + connection +
						" does not exist in the service area shape file. The regions in the shape file are " + serviceRegions.keySet() +
						". Please check whether the correct shape file is used.");
				}
			}
			connectedRegions.computeIfAbsent(connection.getLeft(), r -> new HashSet<>()).add(connection.getRight());
			connectedRegions.computeIfAbsent(connection.getRight(), r -> new HashSet<>()).add(connection.getLeft());
		}
		return connectedRegions;
	}

	@Override
	public Set<String> validateRequest(PassengerRequest passengerRequest) {
		// same as in DefaultPassengerRequestValidator, the request is invalid if fromLink == toLink
		if (passengerRequest.getFromLink() == passengerRequest.getToLink()) {
			return Collections.singleton(EQUAL_FROM_LINK_AND_TO_LINK_CAUSE);
		}

		// check if the two ends of the trip are in two service regions that are connected to each other
		Coord fromCoord = passengerRequest.getFromLink().getToNode().getCoord();
		Coord toCoord = passengerRequest.getToLink().getToNode().getCoord();

		Point fromPoint = MGC.coord2Point(fromCoord);
		Point toPoint = MGC.coord2Point(toCoord);

		String fromRegion = null;
		String toRegion = null;

		for (Map.Entry<String, Geometry> serviceRegion : serviceRegions.entrySet()) {
			if (serviceRegion.getValue().contains(fromPoint)) {
				fromRegion = serviceRegion.getKey();
			}
			if (serviceRegion.getValue().contains(toPoint)) {
				toRegion = serviceRegion.getKey();
			}

			if (fromRegion != null && toRegion != null) {
				break;
			}
		}

		// a region is never connected to itself, so this also rules out trips within the same region
		if (fromRegion != null && connectedRegions.getOrDefault(fromRegion, Set.of()).contains(toRegion)) {
			return Collections.emptySet();
		}

		return Collections.singleton(TRIP_NOT_ALLOWED);
	}
}
