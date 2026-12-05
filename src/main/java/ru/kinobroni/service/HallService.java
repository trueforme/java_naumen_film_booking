package ru.kinobroni.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import ru.kinobroni.domain.Hall;
import ru.kinobroni.domain.Seat;
import ru.kinobroni.repository.HallRepository;
import ru.kinobroni.repository.ScreeningRepository;
import ru.kinobroni.repository.SeatRepository;
import ru.kinobroni.service.dto.HallLayout;
import ru.kinobroni.service.dto.HallSummary;

/** Управление залами и схемой мест. */
@Service
@Transactional(readOnly = true)
public class HallService {

    private static final int MAX_NAME_LENGTH = 100;

    /** Ограничивает объём одной операции генерации мест. */
    private static final int MAX_SEATS = 10_000;

    private final HallRepository halls;
    private final SeatRepository seats;
    private final ScreeningRepository screenings;

    public HallService(HallRepository halls, SeatRepository seats, ScreeningRepository screenings) {
        this.halls = halls;
        this.seats = seats;
        this.screenings = screenings;
    }

    public List<HallSummary> listHalls(boolean includeArchived) {
        List<Hall> result = includeArchived
                ? halls.findAllByOrderByNameAscIdAsc()
                : halls.findByArchivedFalseOrderByNameAscIdAsc();
        return result.stream().map(this::toSummary).toList();
    }

    /** Читает название и места из одного снимка БД. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public HallLayout getLayout(long hallId) {
        Hall hall = halls.findById(hallId).orElseThrow(() -> new HallNotFoundException(hallId));
        return toLayout(hall, seats.findAllByHallIdOrderByRowNumberAscSeatNumberAsc(hallId));
    }

    /** Создаёт зал; seatsPerRow задаёт число мест в каждом ряду, нумерация начинается с 1. */
    @Transactional
    public HallLayout createHall(String name, List<Integer> seatsPerRow) {
        String normalizedName = validateName(name);
        List<Integer> rowSizes = validateLayout(seatsPerRow);
        Hall hall = new Hall();
        hall.setName(normalizedName);
        halls.save(hall);
        return toLayout(hall, seats.saveAll(generateSeats(hall, rowSizes)));
    }

    /** После появления сеансов меняет только название, сохраняя схему и ID мест. */
    @Transactional
    public HallLayout updateHall(long hallId, String name, List<Integer> seatsPerRow) {
        String normalizedName = validateName(name);
        List<Integer> rowSizes = validateLayout(seatsPerRow);
        Hall hall = halls.findByIdForUpdate(hallId).orElseThrow(() -> new HallNotFoundException(hallId));
        if (hall.isArchived()) {
            throw new IllegalStateException("Архивный зал нельзя редактировать");
        }

        List<Seat> currentSeats = seats.findAllByHallIdOrderByRowNumberAscSeatNumberAsc(hallId);
        if (!matchesLayout(currentSeats, rowSizes)) {
            if (screenings.existsByHallId(hallId)) {
                throw new IllegalStateException("Нельзя менять места зала, для которого созданы сеансы");
            }
            seats.deleteAll(currentSeats);
            seats.flush();
            currentSeats = seats.saveAll(generateSeats(hall, rowSizes));
        }
        hall.setName(normalizedName);
        return toLayout(hall, currentSeats);
    }

    @Transactional
    public HallSummary archiveHall(long hallId) {
        Hall hall = halls.findByIdForUpdate(hallId).orElseThrow(() -> new HallNotFoundException(hallId));
        hall.setArchived(true);
        return toSummary(hall);
    }

    private String validateName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Укажите название зала");
        }
        String normalized = name.strip();
        if (normalized.codePointCount(0, normalized.length()) > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException(
                    "Название зала не должно превышать " + MAX_NAME_LENGTH + " символов");
        }
        return normalized;
    }

    private List<Integer> validateLayout(List<Integer> seatsPerRow) {
        if (seatsPerRow == null || seatsPerRow.isEmpty()) {
            throw new IllegalArgumentException("В зале должен быть хотя бы один ряд");
        }
        long totalSeats = 0;
        for (Integer count : seatsPerRow) {
            if (count == null || count < 1) {
                throw new IllegalArgumentException("В каждом ряду должно быть хотя бы одно место");
            }
            totalSeats += count;
            if (totalSeats > MAX_SEATS) {
                throw new IllegalArgumentException("В зале допускается не более " + MAX_SEATS + " мест");
            }
        }
        return List.copyOf(seatsPerRow);
    }

    private List<Seat> generateSeats(Hall hall, List<Integer> rowSizes) {
        List<Seat> result = new ArrayList<>();
        for (int row = 1; row <= rowSizes.size(); row++) {
            for (int number = 1; number <= rowSizes.get(row - 1); number++) {
                Seat seat = new Seat();
                seat.setHall(hall);
                seat.setRowNumber(row);
                seat.setSeatNumber(number);
                result.add(seat);
            }
        }
        return result;
    }

    private boolean matchesLayout(List<Seat> currentSeats, List<Integer> rowSizes) {
        int index = 0;
        for (int row = 1; row <= rowSizes.size(); row++) {
            for (int number = 1; number <= rowSizes.get(row - 1); number++) {
                if (index >= currentSeats.size()) {
                    return false;
                }
                Seat seat = currentSeats.get(index++);
                if (seat.getRowNumber() != row || seat.getSeatNumber() != number) {
                    return false;
                }
            }
        }
        return index == currentSeats.size();
    }

    private HallSummary toSummary(Hall hall) {
        return new HallSummary(hall.getId(), hall.getName(), hall.isArchived());
    }

    private HallLayout toLayout(Hall hall, List<Seat> hallSeats) {
        Map<Integer, List<HallLayout.SeatPosition>> rows = new LinkedHashMap<>();
        for (Seat seat : hallSeats) {
            rows.computeIfAbsent(seat.getRowNumber(), row -> new ArrayList<>())
                    .add(new HallLayout.SeatPosition(seat.getId(), seat.getSeatNumber()));
        }
        List<HallLayout.Row> layoutRows = rows.entrySet().stream()
                .map(row -> new HallLayout.Row(row.getKey(), row.getValue()))
                .toList();
        return new HallLayout(toSummary(hall), layoutRows);
    }
}
