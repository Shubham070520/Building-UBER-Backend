package com.shubh.uber.backend.project.uber.servImplememtation;

import com.shubh.uber.backend.project.uber.dto.DriverDto;
import com.shubh.uber.backend.project.uber.dto.RiderDto;
import com.shubh.uber.backend.project.uber.entities.Driver;
import com.shubh.uber.backend.project.uber.entities.Rating;
import com.shubh.uber.backend.project.uber.entities.Ride;
import com.shubh.uber.backend.project.uber.entities.Rider;
import com.shubh.uber.backend.project.uber.repositories.DriverRepository;
import com.shubh.uber.backend.project.uber.repositories.RatingRepository;
import com.shubh.uber.backend.project.uber.repositories.RiderRepository;
import com.shubh.uber.backend.project.uber.services.Implementations.RatingServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.modelmapper.ModelMapper;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RatingServiceImplTest {

    @Mock private RatingRepository ratingRepository;
    @Mock private DriverRepository driverRepository;
    @Mock private RiderRepository riderRepository;
    @Mock private ModelMapper modelMapper;

    @InjectMocks
    private RatingServiceImpl ratingService;

    private Driver driver;
    private Rider rider;
    private Ride ride;
    private Rating thisRideRating;

    @BeforeEach
    void setUp() {
        driver = Driver.builder().id(1L).rating(0.0).build();
        rider = Rider.builder().id(1L).rating(0.0).build();
        ride = new Ride();
        ride.setId(10L);
        ride.setDriver(driver);
        ride.setRider(rider);
        thisRideRating = Rating.builder().ride(ride).driver(driver).rider(rider).build();
        when(ratingRepository.findByRide(ride)).thenReturn(Optional.of(thisRideRating));
    }

    @Test
    void rateDriver_ignoresRidesThatAreNotRatedYet() {
        Rating oldRated = Rating.builder().driverRating(3).build();
        Rating stillUnrated = Rating.builder().build();   // driverRating == null
        when(ratingRepository.findByDriver(driver)).thenReturn(List.of(oldRated, stillUnrated, thisRideRating));
        when(driverRepository.save(any(Driver.class))).thenAnswer(inv -> inv.getArgument(0));
        when(modelMapper.map(any(Driver.class), any())).thenReturn(new DriverDto());

        ratingService.rateDriver(ride, 5);

        assertThat(driver.getRating()).isEqualTo(4.0);
    }

    @Test
    void rateRider_ignoresRidesThatAreNotRatedYet() {
        Rating oldRated = Rating.builder().riderRating(4).build();
        Rating stillUnrated = Rating.builder().build();   // riderRating == null
        when(ratingRepository.findByRider(rider)).thenReturn(List.of(oldRated, stillUnrated, thisRideRating));
        when(riderRepository.save(any(Rider.class))).thenAnswer(inv -> inv.getArgument(0));
        when(modelMapper.map(any(Rider.class), any())).thenReturn(new RiderDto());

        ratingService.rateRider(ride, 2);

        assertThat(rider.getRating()).isEqualTo(3.0);
    }
}
