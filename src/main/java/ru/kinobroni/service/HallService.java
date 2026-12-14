package ru.kinobroni.service;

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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Управление залами и схемой мест. */
@Service
@Transactional(readOnly = true)
public class HallService {

    private static final int MAX_NAME_LENGTH = 100;

    private static final int MAX_ROWS = 100;

    private static final int MAX_SEATS_PER_ROW = 100;

    static final int MAX_CAPACITY = MAX_ROWS * MAX_SEATS_PER_ROW;

    private final HallRepository halls;
    private final SeatRepository seats;
    private final ScreeningRepository screenings;

    public HallService(HallRepository halls, SeatRepository seats, ScreeningRepository screenings) {
        this.halls = halls;
        this.seats = seats;
        this.screenings = screenings;
    }

    public List<HallSummary> listHalls(boolean includeArchived) {
        List<Hall> result =
                includeArchived
                        ? halls.findAllByOrderByNameAscIdAsc()
                        : halls.findByArchivedFalseOrderByNameAscIdAsc();
        if (result.isEmpty()) {
            return List.of();
        }
        Set<Long> lockedHalls =
                Set.copyOf(
                        screenings.findHallIdsWithScreenings(
                                result.stream().map(Hall::getId).toList()));
        return result.stream()
                .map(hall -> toSummary(hall, lockedHalls.contains(hall.getId())))
                .toList();
    }

    /** Читает название и места из одного снимка БД. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public HallLayout getLayout(long hallId) {
        Hall hall = halls.findById(hallId).orElseThrow(() -> new HallNotFoundException(hallId));
        HallSummary summary = toSummary(hall, screenings.existsByHallId(hallId));
        return toLayout(summary, seats.findAllByHallIdOrderByRowNumberAscSeatNumberAsc(hallId));
    }

    /** Создаёт зал; seatsPerRow задаёт число мест в каждом ряду, нумерация начинается с 1. */
    @Transactional
    public HallLayout createHall(String name, List<Integer> seatsPerRow) {
        String normalizedName = validateName(name);
        List<Integer> rowSizes = validateLayout(seatsPerRow);
        Hall hall = new Hall();
        hall.setName(normalizedName);
        halls.save(hall);
        return toLayout(toSummary(hall, false), seats.saveAll(generateSeats(hall, rowSizes)));
    }

    /** Редактирует зал до появления сеансов. */
    @Transactional
    public HallLayout updateHall(long hallId, String name, List<Integer> seatsPerRow) {
        String normalizedName = validateName(name);
        List<Integer> rowSizes = validateLayout(seatsPerRow);
        Hall hall =
                halls.findByIdForUpdate(hallId)
                        .orElseThrow(() -> new HallNotFoundException(hallId));
        if (hall.isArchived()) {
            throw new HallConflictException("Архивный зал нельзя редактировать");
        }
        if (screenings.existsByHallId(hallId)) {
            throw new HallConflictException("Зал нельзя редактировать: уже созданы сеансы");
        }

        List<Seat> currentSeats = seats.findAllByHallIdOrderByRowNumberAscSeatNumberAsc(hallId);
        if (!matchesLayout(currentSeats, rowSizes)) {
            seats.deleteAll(currentSeats);
            seats.flush();
            currentSeats = seats.saveAll(generateSeats(hall, rowSizes));
        }
        hall.setName(normalizedName);
        return toLayout(toSummary(hall, false), currentSeats);
    }

    @Transactional
    public HallSummary archiveHall(long hallId) {
        Hall hall =
                halls.findByIdForUpdate(hallId)
                        .orElseThrow(() -> new HallNotFoundException(hallId));
        hall.setArchived(true);
        return toSummary(hall, false);
    }

    /** Возвращает зал из архива, сохраняя запрет редактирования при наличии сеансов. */
    @Transactional
    public HallSummary restoreHall(long hallId) {
        Hall hall =
                halls.findByIdForUpdate(hallId)
                        .orElseThrow(() -> new HallNotFoundException(hallId));
        hall.setArchived(false);
        return toSummary(hall, screenings.existsByHallId(hallId));
    }

    private String validateName(String name) {
        if (name == null || name.isBlank()) {
            throw new InputValidationException("name", "Укажите название зала");
        }
        String normalized = name.strip();
        if (normalized.codePointCount(0, normalized.length()) > MAX_NAME_LENGTH) {
            throw new InputValidationException(
                    "name", "Название зала не должно превышать " + MAX_NAME_LENGTH + " символов");
        }
        return normalized;
    }

    private List<Integer> validateLayout(List<Integer> seatsPerRow) {
        if (seatsPerRow == null || seatsPerRow.isEmpty()) {
            throw new InputValidationException(
                    "seatsPerRow", "В зале должен быть хотя бы один ряд");
        }
        if (seatsPerRow.size() > MAX_ROWS) {
            throw new InputValidationException(
                    "seatsPerRow", "В зале допускается не более " + MAX_ROWS + " рядов");
        }
        for (int index = 0; index < seatsPerRow.size(); index++) {
            Integer count = seatsPerRow.get(index);
            String field = "seatsPerRow[" + index + "]";
            if (count == null || count < 1) {
                throw new InputValidationException(field, "В ряду должно быть хотя бы одно место");
            }
            if (count > MAX_SEATS_PER_ROW) {
                throw new InputValidationException(
                        field, "В ряду допускается не более " + MAX_SEATS_PER_ROW + " мест");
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

    private HallSummary toSummary(Hall hall, boolean hasScreenings) {
        return new HallSummary(
                hall.getId(),
                hall.getName(),
                hall.isArchived(),
                hall.isArchived() || hasScreenings);
    }

    private HallLayout toLayout(HallSummary hall, List<Seat> hallSeats) {
        Map<Integer, List<HallLayout.SeatPosition>> rows = new LinkedHashMap<>();
        for (Seat seat : hallSeats) {
            rows.computeIfAbsent(seat.getRowNumber(), row -> new ArrayList<>())
                    .add(new HallLayout.SeatPosition(seat.getId(), seat.getSeatNumber()));
        }
        List<HallLayout.Row> layoutRows =
                rows.entrySet().stream()
                        .map(row -> new HallLayout.Row(row.getKey(), row.getValue()))
                        .toList();
        return new HallLayout(hall, layoutRows);
    }
}
