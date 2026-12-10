import { api } from "../../../api";
import type { RentCalculation, RentCalculatorInput } from "../types/rentCalculator";

const params = (input: RentCalculatorInput) => ({
  ...input,
  ipcLag: input.index === "IPC" ? input.ipcLag ?? 2 : undefined,
});

/** Calculadora de actualización de alquileres (IPC del INDEC / ICL del BCRA), solo admin */
export const calculateRent = async (input: RentCalculatorInput): Promise<RentCalculation> => {
  const { data } = await api.get(`/users/rentCalculator/calculate`, { params: params(input), withCredentials: true });
  return data;
};

/** El mismo cálculo en PDF, con la explicación de cada aumento */
export const downloadRentPdf = async (input: RentCalculatorInput): Promise<Blob> => {
  const { data } = await api.get(`/users/rentCalculator/pdf`, {
    params: params(input),
    withCredentials: true,
    responseType: "blob",
  });
  return data;
};
