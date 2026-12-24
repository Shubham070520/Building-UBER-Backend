package com.shubh.uber.backend.project.uber.servImplememtation;

import com.shubh.uber.backend.project.uber.dto.RideRequestDto;
import com.shubh.uber.backend.project.uber.entities.RideRequest;
import com.shubh.uber.backend.project.uber.entities.Rider;
import com.shubh.uber.backend.project.uber.entities.User;
import com.shubh.uber.backend.project.uber.entities.Wallet;
import com.shubh.uber.backend.project.uber.entities.enums.PaymentMethod;
import com.shubh.uber.backend.project.uber.exceptions.RuntimeConflictException;
import com.shubh.uber.backend.project.uber.repositories.RideRequestRepository;
import com.shubh.uber.backend.project.uber.repositories.RiderRepository;
import com.shubh.uber.backend.project.uber.services.WalletService;
import com.shubh.uber.backend.project.uber.services.Implementations.RiderServiceImpl;
import com.shubh.uber.backend.project.uber.strategies.RideFareCalculationStrategy;
import com.shubh.uber.backend.project.uber.strategies.RideStrategyManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.modelmapper.ModelMapper;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RiderServiceImplTest {

    @Mock private ModelMapper modelMapper;
    @Mock private RideStrategyManager rideStrategyManager;
    @Mock private RideRequestRepository rideRequestRepository;
    @Mock private RiderRepository riderRepository;
    @Mock private WalletService walletService;
    @Mock private RideFareCalculationStrategy fareStrategy;

    @InjectMocks
    private RiderServiceImpl riderService;

    private User user;

    @BeforeEach
    void setUp() {
        user = new User();
        user.setId(1L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
        when(riderRepository.findByUser(user)).thenReturn(Optional.of(Rider.builder().user(user).rating(4.0).build()));
        when(rideStrategyManager.rideFareCalculationStrategy()).thenReturn(fareStrategy);
        when(fareStrategy.calculateFare(any())).thenReturn(200.0);
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void requestRide_withWallet_rejectsWhenBalanceIsTooLow() {
        RideRequest request = new RideRequest();
        request.setPaymentMethod(PaymentMethod.WALLET);
        when(modelMapper.map(any(RideRequestDto.class), any())).thenReturn(request);
        Wallet wallet = new Wallet();
        wallet.setBalance(100.0);
        when(walletService.findByUser(user)).thenReturn(wallet);

        assertThatThrownBy(() -> riderService.requestRide(new RideRequestDto()))
                .isInstanceOf(RuntimeConflictException.class)
                .hasMessageContaining("Insufficient wallet balance");
        verify(rideRequestRepository, never()).save(any());
    }
}
