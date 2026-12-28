// Addresses come from data that others wrote. Only those of the web are followed or loaded.
export const isWeb = (address: string | null): address is string => address !== null && /^https?:\/\//i.test(address)
