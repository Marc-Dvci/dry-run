import { Limiter, day } from "../src/service.js";

const limiter = new Limiter();

export const onRequest = ({ request, env }) => day(request, env, { limiter });
