package ru.kinobroni.web.admin;

import java.util.ArrayList;
import java.util.List;
import ru.kinobroni.service.InputValidationException;
import ru.kinobroni.service.dto.HallLayout;

/** Форма зала с числом мест в каждом ряду. */
public class HallForm {

    private String name;
    private List<String> seatsPerRow = new ArrayList<>(List.of(""));

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public List<String> getSeatsPerRow() {
        return seatsPerRow;
    }

    public void setSeatsPerRow(List<String> seatsPerRow) {
        this.seatsPerRow = seatsPerRow == null ? new ArrayList<>() : new ArrayList<>(seatsPerRow);
    }

    public List<Integer> rowSizes() {
        List<Integer> sizes = new ArrayList<>(seatsPerRow.size());
        for (int index = 0; index < seatsPerRow.size(); index++) {
            String value = seatsPerRow.get(index);
            try {
                sizes.add(Integer.parseInt(value == null ? "" : value.strip()));
            } catch (NumberFormatException error) {
                throw new InputValidationException("seatsPerRow[" + index + "]", "Укажите целое число мест в каждом ряду");
            }
        }
        return sizes;
    }

    public static HallForm from(HallLayout layout) {
        HallForm form = new HallForm();
        form.setName(layout.hall().name());
        form.setSeatsPerRow(layout.rows().stream().map(row -> Integer.toString(row.seats().size())).toList());
        return form;
    }
}
