package com.shubh.uber.backend.project.uber.repositories;

import com.shubh.uber.backend.project.uber.TestContainerConfiguration;
import com.shubh.uber.backend.project.uber.entities.Driver;
import com.shubh.uber.backend.project.uber.entities.User;
import com.shubh.uber.backend.project.uber.entities.enums.Role;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestContainerConfiguration.class)
class DriverRepositoryTest {

    private static final GeometryFactory GEOMETRY = new GeometryFactory(new PrecisionModel(), 4326);

    @Autowired
    private DriverRepository driverRepository;

    @Autowired
    private UserRepository userRepository;

    private static Point point(double lon, double lat) {
        return GEOMETRY.createPoint(new Coordinate(lon, lat));
    }

    private Driver saveDriver(String email, double lon, double lat, double rating) {
        User user = new User();
        user.setName(email);
        user.setEmail(email);
        user.setPassword("x");
        user.setRoles(new HashSet<>(Set.of(Role.DRIVER)));
        userRepository.save(user);
        return driverRepository.save(Driver.builder()
                .user(user).rating(rating).available(true).vehicleId(email)
                .currentLocation(point(lon, lat)).build());
    }

    @Test
    void nearestDrivers_onlyReturnsDriversWithin10Km() {
        Point pickup = point(77.2090, 28.6139);                         // New Delhi
        Driver near = saveDriver("near@test.com", 77.2190, 28.6139, 4.0); // ~1 km away
        saveDriver("far@test.com", 76.2090, 28.6139, 5.0);              // ~98 km away

        List<Driver> drivers = driverRepository.findTenNearestDrivers(pickup);

        assertThat(drivers).extracting(Driver::getId).containsExactly(near.getId());
    }

    @Test
    void topRatedDrivers_onlyReturnsDriversWithin15Km() {
        Point pickup = point(77.2090, 28.6139);
        Driver near = saveDriver("near2@test.com", 77.2290, 28.6139, 4.0); // ~2 km away
        saveDriver("far2@test.com", 77.4090, 28.6139, 5.0);              // ~20 km away

        List<Driver> drivers = driverRepository.findTenNearbyTopRatedDrivers(pickup);

        assertThat(drivers).extracting(Driver::getId).containsExactly(near.getId());
    }
}
