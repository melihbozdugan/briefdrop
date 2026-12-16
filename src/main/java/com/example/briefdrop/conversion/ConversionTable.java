package com.example.briefdrop.conversion;

import java.util.ArrayList;
import java.util.List;

/**
 * Simple string table used while validating and rendering AI-generated XLSX output.
 */
public record ConversionTable(List<String> headers, List<List<String>> rows) {

    public ConversionTable {
        List<String> safeHeaders = new ArrayList<>();
        if (headers != null) {
            for (String header : headers) {
                safeHeaders.add(header == null ? "" : header);
            }
        }
        headers = List.copyOf(safeHeaders);

        List<List<String>> safeRows = new ArrayList<>();
        if (rows != null) {
            for (List<String> row : rows) {
                List<String> safeRow = new ArrayList<>();
                if (row != null) {
                    for (String value : row) {
                        safeRow.add(value == null ? "" : value);
                    }
                }
                safeRows.add(List.copyOf(safeRow));
            }
        }
        rows = List.copyOf(safeRows);
    }

    public int columnCount() {
        int max = headers.size();
        for (List<String> row : rows) {
            if (row.size() > max) {
                max = row.size();
            }
        }
        return max;
    }
}
